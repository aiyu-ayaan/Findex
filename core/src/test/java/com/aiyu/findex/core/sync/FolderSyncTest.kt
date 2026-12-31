package com.aiyu.findex.core.sync

import com.aiyu.findex.core.db.SyncFileEntity
import com.aiyu.findex.core.db.SyncJobDao
import com.aiyu.findex.core.db.SyncJobEntity
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.network.NetworkProtocol
import com.aiyu.findex.core.network.NetworkServer
import com.aiyu.findex.core.network.SmbPath
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class FolderSyncTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `upload replace rolls back to original remote file when final rename fails`() = runBlocking {
        val localDir = temp.newFolder("local")
        val localFile = File(localDir, "note.txt").apply {
            writeText("new local content")
            setLastModified(5_000L)
        }
        val remote = FakeSyncRemote().apply {
            mkdirSync("sync")
            putFile("sync/note.txt", "original remote content", mtime = 2_000L)
            failRenamePredicate = { from, to -> from.endsWith(FolderSync.PART_SUFFIX) && to == "sync/note.txt" }
        }
        val dao = FakeSyncJobDao().apply {
            upsertFile(SyncFileEntity(1L, "note.txt", 10L, 1_000L, 23L, 2_000L))
        }
        val sync = FolderSync(remote, dao) {}
        val job = SyncJobEntity(id = 1L, name = "test", sourceDir = localDir.path, serverId = 1L, remoteDir = "sync")

        val outcome = sync.run(job)

        assertEquals(0, outcome.uploaded)
        assertEquals(1, outcome.failed)
        assertEquals("original remote content", remote.readText("sync/note.txt"))
        assertNull(remote.readTextOrNull("sync/note.txt${FolderSync.PART_SUFFIX}"))
        assertNull(remote.readTextOrNull("sync/note.txt${FolderSync.BACKUP_SUFFIX}"))
        assertEquals("new local content", localFile.readText())
    }

    @Test
    fun `next sync recovers backup file after mid-replace network drop and cleans stale part`() = runBlocking {
        val localDir = temp.newFolder("local")
        File(localDir, "doc.txt").apply {
            writeText("updated phone version")
            setLastModified(9_000L)
        }
        // Simulate a network drop right after renaming target -> .findex-bak and before renaming .findex-part -> target.
        val remote = FakeSyncRemote().apply {
            mkdirSync("sync")
            putFile("sync/doc.txt${FolderSync.BACKUP_SUFFIX}", "old server version", mtime = 2_000L)
            putFile("sync/doc.txt${FolderSync.PART_SUFFIX}", "updated phone version", mtime = 8_000L)
        }
        val dao = FakeSyncJobDao().apply {
            upsertFile(SyncFileEntity(1L, "doc.txt", 18L, 1_000L, 18L, 2_000L))
        }
        // Run with DOWNLOAD direction first to confirm backup is restored (not treated as deleted!) and .findex-part cleaned.
        val sync = FolderSync(remote, dao) {}
        val inspectJob = SyncJobEntity(
            id = 1L,
            name = "test",
            sourceDir = localDir.path,
            serverId = 1L,
            remoteDir = "sync",
            direction = SyncDirection.DOWNLOAD.name,
            mirrorDeletes = true
        )

        val outcome = sync.run(inspectJob)

        assertEquals(0, outcome.failed)
        assertEquals(0, outcome.deleted)
        assertEquals("old server version", remote.readText("sync/doc.txt"))
        assertNull(remote.readTextOrNull("sync/doc.txt${FolderSync.BACKUP_SUFFIX}"))
        assertNull(remote.readTextOrNull("sync/doc.txt${FolderSync.PART_SUFFIX}"))
    }

    @Test
    fun `scanRemote preserves in-flight part file when target is missing and deletes stale part when target exists`() = runBlocking {
        val localDir = temp.newFolder("local")
        val remote = FakeSyncRemote().apply {
            mkdirSync("sync")
            // Missing target -> .findex-part must NOT be wiped.
            putFile("sync/inflight.bin${FolderSync.PART_SUFFIX}", "partial upload", mtime = 3_000L)
            // Existing target -> stale .findex-part SHOULD be cleaned up.
            putFile("sync/done.txt", "finished", mtime = 3_000L)
            putFile("sync/done.txt${FolderSync.PART_SUFFIX}", "old temp", mtime = 2_000L)
        }
        val dao = FakeSyncJobDao()
        val sync = FolderSync(remote, dao) {}
        val job = SyncJobEntity(
            id = 1L,
            name = "test",
            sourceDir = localDir.path,
            serverId = 1L,
            remoteDir = "sync",
            direction = SyncDirection.UPLOAD.name
        )

        sync.run(job)

        assertNotNull(
            "in-flight .findex-part with missing target must not be deleted",
            remote.readTextOrNull("sync/inflight.bin${FolderSync.PART_SUFFIX}")
        )
        assertNull(
            "stale .findex-part with existing target should be cleaned up",
            remote.readTextOrNull("sync/done.txt${FolderSync.PART_SUFFIX}")
        )
        assertEquals("finished", remote.readText("sync/done.txt"))
    }

    @Test
    fun `madeDirs cache is scoped per sync run so externally deleted remote folders are recreated`() = runBlocking {
        val localDir = temp.newFolder("local")
        val subDir = File(localDir, "photos").apply { mkdirs() }
        File(subDir, "a.jpg").writeText("photo a")

        val remote = FakeSyncRemote().apply { mkdirSync("sync") }
        val dao = FakeSyncJobDao()
        val sync = FolderSync(remote, dao) {}
        val job = SyncJobEntity(
            id = 1L,
            name = "test",
            sourceDir = localDir.path,
            serverId = 1L,
            remoteDir = "sync",
            direction = SyncDirection.UPLOAD.name
        )

        // First run creates sync/photos and uploads a.jpg.
        val first = sync.run(job)
        assertEquals(1, first.uploaded)
        assertEquals(0, first.failed)
        assertTrue(remote.hasDir("sync/photos"))

        // Remote folder is deleted externally between sync runs.
        remote.removeDirRecursive("sync/photos")
        assertFalse(remote.hasDir("sync/photos"))

        // Add another file and run again on the same FolderSync singleton instance.
        File(subDir, "b.jpg").writeText("photo b")
        val second = sync.run(job)

        assertEquals(0, second.failed)
        assertTrue(remote.hasDir("sync/photos"))
        assertEquals("photo b", remote.readText("sync/photos/b.jpg"))
    }

    @Test
    fun `Rules keeps filters out backup suffix files`() {
        val rules = FolderSync.Rules(SyncDirection.TWO_WAY, ConflictPolicy.NEWER, false, skipHidden = true, excludes = "")
        assertFalse(rules.keeps("a.jpg${FolderSync.BACKUP_SUFFIX}", "a.jpg${FolderSync.BACKUP_SUFFIX}"))
        assertFalse(rules.keeps("a.jpg${FolderSync.PART_SUFFIX}", "a.jpg${FolderSync.PART_SUFFIX}"))
        assertTrue(rules.keeps("a.jpg", "a.jpg"))
    }

    private class FakeSyncRemote : SyncRemote {
        private data class Entry(val bytes: ByteArray, val mtime: Long)

        private val dirs = linkedSetOf("")
        private val files = linkedMapOf<String, Entry>()
        var failRenamePredicate: (from: String, to: String) -> Boolean = { _, _ -> false }

        fun mkdirSync(path: String) {
            val clean = path.trim('/')
            if (clean.isEmpty()) return
            var cur = ""
            for (seg in clean.split('/')) {
                cur = if (cur.isEmpty()) seg else "$cur/$seg"
                dirs += cur
            }
        }

        fun hasDir(path: String): Boolean = path.trim('/') in dirs

        fun removeDirRecursive(path: String) {
            val clean = path.trim('/')
            dirs.removeAll { it == clean || it.startsWith("$clean/") }
            files.keys.removeAll { it.startsWith("$clean/") }
        }

        fun putFile(path: String, text: String, mtime: Long = 1_000L) {
            val clean = path.trim('/')
            val parent = clean.substringBeforeLast('/', "")
            if (parent.isNotEmpty() && parent !in dirs) throw IOException("Missing dir: $parent")
            files[clean] = Entry(text.toByteArray(), mtime)
        }

        fun readText(path: String): String =
            readTextOrNull(path) ?: throw AssertionError("Missing remote file: $path")

        fun readTextOrNull(path: String): String? =
            files[path.trim('/')]?.bytes?.decodeToString()

        override suspend fun server(id: Long): NetworkServer =
            NetworkServer(id, "test", "127.0.0.1", "share", "u", "", NetworkProtocol.SMB)

        override fun isLocked(server: NetworkServer): Boolean = false

        override suspend fun list(serverId: Long, inner: String): List<StorageItem> {
            val clean = inner.trim('/')
            if (clean !in dirs) throw IOException("Dir not found: $clean")
            val prefix = if (clean.isEmpty()) "" else "$clean/"
            val result = mutableListOf<StorageItem>()
            for (d in dirs) {
                if (d.isEmpty() || !d.startsWith(prefix)) continue
                val rest = d.removePrefix(prefix)
                if ('/' !in rest && rest.isNotEmpty()) {
                    result += StorageItem(SmbPath.of(serverId, d), rest, isDirectory = true)
                }
            }
            for ((path, entry) in files) {
                if (!path.startsWith(prefix)) continue
                val rest = path.removePrefix(prefix)
                if ('/' !in rest && rest.isNotEmpty()) {
                    result += StorageItem(
                        path = SmbPath.of(serverId, path),
                        name = rest,
                        size = entry.bytes.size.toLong(),
                        lastModified = entry.mtime,
                        isDirectory = false
                    )
                }
            }
            return result
        }

        override suspend fun stat(serverId: Long, inner: String): StorageItem? {
            val clean = inner.trim('/')
            if (clean in dirs) {
                return StorageItem(SmbPath.of(serverId, clean), clean.substringAfterLast('/'), isDirectory = true)
            }
            val entry = files[clean] ?: return null
            return StorageItem(
                path = SmbPath.of(serverId, clean),
                name = clean.substringAfterLast('/'),
                size = entry.bytes.size.toLong(),
                lastModified = entry.mtime,
                isDirectory = false
            )
        }

        override suspend fun mkdir(serverId: Long, inner: String) {
            val clean = inner.trim('/')
            val parent = clean.substringBeforeLast('/', "")
            if (parent.isNotEmpty() && parent !in dirs) throw IOException("Missing parent: $parent")
            dirs += clean
        }

        override suspend fun delete(serverId: Long, inner: String, isDirectory: Boolean) {
            val clean = inner.trim('/')
            if (isDirectory) removeDirRecursive(clean) else files.remove(clean)
        }

        override suspend fun rename(serverId: Long, inner: String, newInner: String) {
            val from = inner.trim('/')
            val to = newInner.trim('/')
            if (failRenamePredicate(from, to)) throw IOException("Simulated rename failure: $from -> $to")
            val entry = files.remove(from) ?: throw IOException("Source not found: $from")
            val parent = to.substringBeforeLast('/', "")
            if (parent.isNotEmpty() && parent !in dirs) {
                files[from] = entry
                throw IOException("Target dir missing: $parent")
            }
            files[to] = entry
        }

        override suspend fun <T> read(serverId: Long, inner: String, block: suspend (InputStream) -> T): T {
            val entry = files[inner.trim('/')] ?: throw IOException("Not found: $inner")
            return ByteArrayInputStream(entry.bytes).use { block(it) }
        }

        override suspend fun <T> write(serverId: Long, inner: String, block: suspend (OutputStream) -> T): T {
            val clean = inner.trim('/')
            val parent = clean.substringBeforeLast('/', "")
            if (parent.isNotEmpty() && parent !in dirs) throw IOException("Parent dir missing: $parent")
            val out = ByteArrayOutputStream()
            val res = out.use { block(it) }
            files[clean] = Entry(out.toByteArray(), System.currentTimeMillis())
            return res
        }
    }

    private class FakeSyncJobDao : SyncJobDao {
        private val fileIndex = linkedMapOf<Pair<Long, String>, SyncFileEntity>()

        override fun observeAll(): Flow<List<SyncJobEntity>> = emptyFlow()
        override suspend fun all(): List<SyncJobEntity> = emptyList()
        override suspend fun byId(id: Long): SyncJobEntity? = null
        override suspend fun upsert(job: SyncJobEntity): Long = job.id
        override suspend fun delete(id: Long) {}
        override suspend fun recordRun(id: Long, at: Long, up: Int, down: Int, deleted: Int, conflicts: Int, failed: Int, error: String?) {}
        override suspend fun files(jobId: Long): List<SyncFileEntity> = fileIndex.values.filter { it.jobId == jobId }
        override suspend fun upsertFile(file: SyncFileEntity) { fileIndex[file.jobId to file.path] = file }
        override suspend fun deleteFile(jobId: Long, path: String) { fileIndex.remove(jobId to path) }
        override suspend fun deleteFiles(jobId: Long) { fileIndex.keys.removeAll { it.first == jobId } }
    }
}
