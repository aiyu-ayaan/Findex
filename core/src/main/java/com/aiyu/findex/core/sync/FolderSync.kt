package com.aiyu.findex.core.sync

import com.aiyu.findex.core.db.SyncFileEntity
import com.aiyu.findex.core.db.SyncJobDao
import com.aiyu.findex.core.db.SyncJobEntity
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.network.NetworkServer
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.operation.FileOperationExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncDirection { TWO_WAY, UPLOAD, DOWNLOAD }

/** What to do when a file changed on both sides since the last sync. */
enum class ConflictPolicy { NEWER, PHONE, SERVER, KEEP_BOTH, SKIP }

/** What one run did. [error] is set when the run could not start or stopped early. */
data class SyncOutcome(
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val deleted: Int = 0,
    val conflicts: Int = 0,
    val failed: Int = 0,
    val error: String? = null
)

/** Size and modification time of a file on one side. */
data class FileMeta(val size: Long, val modified: Long)

enum class SyncAction { NONE, RECORD, FORGET, UPLOAD, DOWNLOAD, DELETE_LOCAL, DELETE_REMOTE, KEEP_BOTH, SKIP_CONFLICT }

internal interface SyncRemote {
    suspend fun server(id: Long): NetworkServer?
    fun isLocked(server: NetworkServer): Boolean
    suspend fun list(serverId: Long, inner: String): List<StorageItem>
    suspend fun stat(serverId: Long, inner: String): StorageItem?
    suspend fun mkdir(serverId: Long, inner: String)
    suspend fun delete(serverId: Long, inner: String, isDirectory: Boolean)
    suspend fun rename(serverId: Long, inner: String, newInner: String)
    suspend fun <T> read(serverId: Long, inner: String, block: suspend (InputStream) -> T): T
    suspend fun <T> write(serverId: Long, inner: String, block: suspend (OutputStream) -> T): T
}

private class SmbSyncRemote(private val smb: SmbRepository) : SyncRemote {
    override suspend fun server(id: Long): NetworkServer? = smb.server(id)
    override fun isLocked(server: NetworkServer): Boolean = smb.isLocked(server)
    override suspend fun list(serverId: Long, inner: String): List<StorageItem> = smb.list(serverId, inner)
    override suspend fun stat(serverId: Long, inner: String): StorageItem? = smb.stat(serverId, inner)
    override suspend fun mkdir(serverId: Long, inner: String) = smb.mkdir(serverId, inner)
    override suspend fun delete(serverId: Long, inner: String, isDirectory: Boolean) = smb.delete(serverId, inner, isDirectory)
    override suspend fun rename(serverId: Long, inner: String, newInner: String) = smb.rename(serverId, inner, newInner)
    override suspend fun <T> read(serverId: Long, inner: String, block: suspend (InputStream) -> T): T = smb.read(serverId, inner, block)
    override suspend fun <T> write(serverId: Long, inner: String, block: suspend (OutputStream) -> T): T = smb.write(serverId, inner, block)
}

/**
 * Syncs a phone folder with a folder on a saved network server, by the job's rules.
 * Each path is compared with its state at the last sync ([SyncFileEntity]) to tell which side changed.
 * Remote writes go to a [PART_SUFFIX] file first and are swapped in via a [BACKUP_SUFFIX] backup,
 * so a stopped transfer or failed rename never loses the previous remote copy.
 * Deletions go to the Recycle Bin on the phone and to [DELETED_DIR] on the server.
 */
@Singleton
class FolderSync internal constructor(
    private val remote: SyncRemote,
    private val dao: SyncJobDao,
    private val trashLocal: suspend (List<String>) -> Unit
) {
    @Inject
    constructor(
        smb: SmbRepository,
        dao: SyncJobDao,
        executor: FileOperationExecutor
    ) : this(
        remote = SmbSyncRemote(smb),
        dao = dao,
        trashLocal = { paths -> executor.execute(FileOperation.Trash(paths)) {} }
    )

    suspend fun run(job: SyncJobEntity, onFile: (name: String, done: Int) -> Unit = { _, _ -> }): SyncOutcome {
        val root = File(job.sourceDir)
        if (!root.isDirectory) return SyncOutcome(error = ERROR_SOURCE_MISSING)
        val server = remote.server(job.serverId) ?: return SyncOutcome(error = ERROR_SERVER_MISSING)
        if (remote.isLocked(server)) return SyncOutcome(error = ERROR_LOCKED)
        val rules = Rules.of(job)
        val remoteRoot = job.remoteDir.trim('/')
        // Scoped per sync run so externally deleted remote directories are recreated on the next run.
        val madeDirs = mutableSetOf<String>()

        val local = try { scanLocal(root, rules) } catch (e: Exception) { return SyncOutcome(error = e.message ?: "local") }
        val remoteFiles = try {
            ensureDir(job.serverId, remoteRoot, madeDirs)
            scanRemote(job.serverId, remoteRoot, "", rules)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SyncOutcome(error = e.message ?: e.javaClass.simpleName)
        }
        val index = dao.files(job.id).associateBy { it.path }

        var up = 0; var down = 0; var deleted = 0; var conflicts = 0; var failed = 0; var done = 0
        val toTrash = mutableListOf<String>()
        for (path in (local.keys + remoteFiles.keys + index.keys).sorted()) {
            currentCoroutineContext().ensureActive()
            val l = local[path]; val r = remoteFiles[path]; val i = index[path]
            val action = decide(l, r, i?.let { Indexed(FileMeta(it.localSize, it.localModified), FileMeta(it.remoteSize, it.remoteModified)) }, rules)
            if (action == SyncAction.KEEP_BOTH || action == SyncAction.SKIP_CONFLICT) conflicts++
            val remotePath = join(remoteRoot, path)
            val localFile = File(root, path)
            try {
                when (action) {
                    SyncAction.NONE, SyncAction.SKIP_CONFLICT -> Unit
                    SyncAction.RECORD -> record(job, path, localFile, remotePath)
                    SyncAction.FORGET -> dao.deleteFile(job.id, path)
                    SyncAction.UPLOAD -> { upload(job.serverId, localFile, remotePath, replace = r != null, madeDirs = madeDirs); record(job, path, localFile, remotePath); up++ }
                    SyncAction.DOWNLOAD -> { download(job.serverId, remotePath, localFile); record(job, path, localFile, remotePath); down++ }
                    SyncAction.DELETE_LOCAL -> { toTrash += localFile.absolutePath; dao.deleteFile(job.id, path); deleted++ }
                    SyncAction.DELETE_REMOTE -> { trashRemote(job.serverId, remoteRoot, path, madeDirs); dao.deleteFile(job.id, path); deleted++ }
                    SyncAction.KEEP_BOTH -> {
                        // The phone's copy keeps the name; the server's copy comes down beside it, then both go up.
                        val copyPath = conflictName(path)
                        val copyFile = File(root, copyPath)
                        download(job.serverId, remotePath, copyFile)
                        upload(job.serverId, copyFile, join(remoteRoot, copyPath), replace = false, madeDirs = madeDirs)
                        record(job, copyPath, copyFile, join(remoteRoot, copyPath))
                        upload(job.serverId, localFile, remotePath, replace = true, madeDirs = madeDirs)
                        record(job, path, localFile, remotePath)
                        up += 2; down++
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
            if (action != SyncAction.NONE && action != SyncAction.RECORD && action != SyncAction.FORGET) onFile(path.substringAfterLast('/'), ++done)
        }
        if (toTrash.isNotEmpty()) {
            runCatching { trashLocal(toTrash) }.onFailure { if (it is CancellationException) throw it; failed += toTrash.size; deleted -= toTrash.size }
        }
        return SyncOutcome(up, down, deleted, conflicts, failed)
    }

    private fun scanLocal(root: File, rules: Rules): Map<String, FileMeta> {
        val out = HashMap<String, FileMeta>()
        root.walkTopDown()
            .onEnter { it == root || rules.keeps(it.relativeTo(root).invariantSeparatorsPath, it.name) }
            .filter { it.isFile }
            .forEach { f ->
                val rel = f.relativeTo(root).invariantSeparatorsPath
                if (rules.keeps(rel, f.name)) out[rel] = FileMeta(f.length(), f.lastModified())
            }
        return out
    }

    private suspend fun scanRemote(serverId: Long, remoteRoot: String, rel: String, rules: Rules): Map<String, FileMeta> {
        val out = HashMap<String, FileMeta>()
        val entries = remote.list(serverId, join(remoteRoot, rel))
        val presentNames = entries.mapTo(HashSet()) { it.name }

        // Pass 1: recover or clean up .findex-bak backups left by an interrupted replace.
        for (item in entries) {
            currentCoroutineContext().ensureActive()
            if (!item.name.endsWith(BACKUP_SUFFIX) || item.isDirectory) continue
            val originalName = item.name.removeSuffix(BACKUP_SUFFIX)
            val backupRemote = join(remoteRoot, join(rel, item.name))
            if (originalName in presentNames) {
                // Replacement already succeeded; remove leftover backup.
                runCatching { remote.delete(serverId, backupRemote, isDirectory = false) }
            } else if (originalName.isNotEmpty()) {
                // Target is missing (interrupted mid-swap); restore backup so the previous remote copy is preserved.
                val originalRel = join(rel, originalName)
                val targetRemote = join(remoteRoot, originalRel)
                val restored = runCatching { remote.rename(serverId, backupRemote, targetRemote) }.isSuccess
                if (restored) {
                    presentNames += originalName
                    if (rules.keeps(originalRel, originalName)) {
                        val recovered = runCatching { remote.stat(serverId, targetRemote) }.getOrNull()
                        out[originalRel] = FileMeta(
                            recovered?.size ?: item.size,
                            recovered?.lastModified ?: item.lastModified
                        )
                    }
                }
            }
        }

        // Pass 2: clean up .findex-part files ONLY when their target already exists on the server,
        // so an in-flight or unrenamed upload is never wiped when target is missing.
        for (item in entries) {
            currentCoroutineContext().ensureActive()
            if (!item.name.endsWith(PART_SUFFIX) || item.isDirectory) continue
            val originalName = item.name.removeSuffix(PART_SUFFIX)
            if (originalName in presentNames) {
                runCatching { remote.delete(serverId, join(remoteRoot, join(rel, item.name)), isDirectory = false) }
            }
        }

        // Pass 3: collect real files and recurse into subdirectories.
        for (item in entries) {
            currentCoroutineContext().ensureActive()
            if (item.name.endsWith(PART_SUFFIX) || item.name.endsWith(BACKUP_SUFFIX)) continue
            val childRel = join(rel, item.name)
            if (rel.isEmpty() && item.name == DELETED_DIR) continue
            if (!rules.keeps(childRel, item.name)) continue
            if (item.isDirectory) out += scanRemote(serverId, remoteRoot, childRel, rules)
            else out[childRel] = FileMeta(item.size, item.lastModified)
        }
        return out
    }

    private suspend fun record(job: SyncJobEntity, path: String, local: File, remotePath: String) {
        val remoteItem = remote.stat(job.serverId, remotePath) ?: return
        dao.upsertFile(SyncFileEntity(job.id, path, local.length(), local.lastModified(), remoteItem.size, remoteItem.lastModified))
    }

    private suspend fun ensureDir(serverId: Long, inner: String, madeDirs: MutableSet<String>) {
        if (inner.isEmpty() || inner in madeDirs) return
        if (remote.stat(serverId, inner)?.isDirectory != true) {
            ensureDir(serverId, inner.substringBeforeLast('/', ""), madeDirs)
            remote.mkdir(serverId, inner)
        }
        madeDirs += inner
    }

    private suspend fun upload(
        serverId: Long,
        file: File,
        target: String,
        replace: Boolean,
        madeDirs: MutableSet<String>
    ) {
        ensureDir(serverId, target.substringBeforeLast('/', ""), madeDirs)
        val part = target + PART_SUFFIX
        val dest = if (replace) part else target
        try {
            file.inputStream().use { input -> remote.write(serverId, dest) { input.copyTo(it, BUFFER) } }
        } catch (e: Throwable) {
            runCatching { remote.delete(serverId, dest, isDirectory = false) }
            throw e
        }
        if (replace) {
            val backup = target + BACKUP_SUFFIX
            val hadTarget = remote.stat(serverId, target) != null
            if (hadTarget) {
                if (remote.stat(serverId, backup) != null) {
                    remote.delete(serverId, backup, isDirectory = false)
                }
                try {
                    remote.rename(serverId, target, backup)
                } catch (e: Throwable) {
                    runCatching { remote.delete(serverId, part, isDirectory = false) }
                    throw e
                }
            }
            try {
                remote.rename(serverId, part, target)
            } catch (e: Throwable) {
                if (hadTarget) {
                    val rolledBack = runCatching { remote.rename(serverId, backup, target) }.isSuccess
                    if (rolledBack) runCatching { remote.delete(serverId, part, isDirectory = false) }
                }
                throw e
            }
            if (hadTarget) {
                runCatching { remote.delete(serverId, backup, isDirectory = false) }
            }
        }
    }

    private suspend fun download(serverId: Long, source: String, target: File) {
        val dir = target.parentFile ?: throw IllegalStateException("no parent")
        if (!dir.isDirectory && !dir.mkdirs()) throw IllegalStateException("mkdir ${dir.name}")
        val part = File(dir, "." + target.name + PART_SUFFIX)
        try {
            part.outputStream().use { out -> remote.read(serverId, source) { it.copyTo(out, BUFFER) } }
            if (!part.renameTo(target)) throw IllegalStateException("rename ${target.name}")
        } finally {
            part.delete()
        }
    }

    /** Moves a server file into `<remote root>/.findex-deleted/<path>`, replacing an older deleted copy. */
    private suspend fun trashRemote(serverId: Long, remoteRoot: String, path: String, madeDirs: MutableSet<String>) {
        val target = join(join(remoteRoot, DELETED_DIR), path)
        ensureDir(serverId, target.substringBeforeLast('/', ""), madeDirs)
        if (remote.stat(serverId, target) != null) remote.delete(serverId, target, isDirectory = false)
        remote.rename(serverId, join(remoteRoot, path), target)
    }

    data class Indexed(val local: FileMeta, val remote: FileMeta)

    class Rules(
        val direction: SyncDirection,
        val conflict: ConflictPolicy,
        val mirrorDeletes: Boolean,
        val skipHidden: Boolean,
        excludes: String
    ) {
        private val patterns = excludes.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }.map(::globToRegex)

        /** False for hidden names (when skipped), sync temp/backup files and anything an exclude pattern matches. */
        fun keeps(relPath: String, name: String): Boolean =
            !(skipHidden && name.startsWith('.')) && !name.endsWith(PART_SUFFIX) && !name.endsWith(BACKUP_SUFFIX) &&
                patterns.none { it.matches(name) || it.matches(relPath) }

        companion object {
            fun of(job: SyncJobEntity) = Rules(
                runCatching { SyncDirection.valueOf(job.direction) }.getOrDefault(SyncDirection.TWO_WAY),
                runCatching { ConflictPolicy.valueOf(job.conflict) }.getOrDefault(ConflictPolicy.NEWER),
                job.mirrorDeletes, job.skipHidden, job.excludes
            )

            fun globToRegex(glob: String): Regex {
                val sb = StringBuilder()
                var i = 0
                while (i < glob.length) {
                    val c = glob[i]
                    when {
                        c == '*' && glob.getOrNull(i + 1) == '*' -> { sb.append(".*"); i++ }
                        c == '*' -> sb.append("[^/]*")
                        c == '?' -> sb.append("[^/]")
                        else -> sb.append(Regex.escape(c.toString()))
                    }
                    i++
                }
                return Regex(sb.toString(), RegexOption.IGNORE_CASE)
            }
        }
    }

    companion object {
        const val PART_SUFFIX = ".findex-part"
        const val BACKUP_SUFFIX = ".findex-bak"
        const val DELETED_DIR = ".findex-deleted"
        const val ERROR_SOURCE_MISSING = "source-missing"
        const val ERROR_SERVER_MISSING = "server-missing"
        const val ERROR_LOCKED = "locked"
        private const val BUFFER = 256 * 1024

        /**
         * What to do with one path. [l] / [r] are the phone and server copies now (null when absent),
         * [i] their state after the last sync (null when never synced).
         */
        fun decide(l: FileMeta?, r: FileMeta?, i: Indexed?, rules: Rules): SyncAction {
            val localChanged = l != null && (i == null || l != i.local)
            val remoteChanged = r != null && (i == null || r != i.remote)
            val up = rules.direction != SyncDirection.DOWNLOAD
            val down = rules.direction != SyncDirection.UPLOAD
            return when {
                l == null && r == null -> if (i != null) SyncAction.FORGET else SyncAction.NONE
                l != null && r != null -> when {
                    // First sight of a file on both sides: same size counts as the same file.
                    i == null && l.size == r.size -> SyncAction.RECORD
                    i != null && !localChanged && !remoteChanged -> SyncAction.NONE
                    i != null && localChanged && !remoteChanged -> if (up) SyncAction.UPLOAD else SyncAction.NONE
                    i != null && !localChanged && remoteChanged -> if (down) SyncAction.DOWNLOAD else SyncAction.NONE
                    // Both changed, or both new with different sizes.
                    !up -> SyncAction.DOWNLOAD
                    !down -> SyncAction.UPLOAD
                    else -> when (rules.conflict) {
                        ConflictPolicy.NEWER -> if (l.modified >= r.modified) SyncAction.UPLOAD else SyncAction.DOWNLOAD
                        ConflictPolicy.PHONE -> SyncAction.UPLOAD
                        ConflictPolicy.SERVER -> SyncAction.DOWNLOAD
                        ConflictPolicy.KEEP_BOTH -> SyncAction.KEEP_BOTH
                        ConflictPolicy.SKIP -> SyncAction.SKIP_CONFLICT
                    }
                }
                l != null -> when {
                    !up -> if (i != null && rules.mirrorDeletes && down) SyncAction.DELETE_LOCAL else SyncAction.NONE
                    // New on the phone, or the server copy is gone: deleted there only counts when mirrored and not edited here.
                    i != null && rules.mirrorDeletes && down && !localChanged -> SyncAction.DELETE_LOCAL
                    else -> SyncAction.UPLOAD
                }
                else -> when {
                    !down -> if (i != null && rules.mirrorDeletes && up) SyncAction.DELETE_REMOTE
                        else if (i != null) SyncAction.FORGET else SyncAction.NONE
                    i != null && rules.mirrorDeletes && up && !remoteChanged -> SyncAction.DELETE_REMOTE
                    else -> SyncAction.DOWNLOAD
                }
            }
        }

        /** `a/photo.jpg` becomes `a/photo (server 2026-12-08 1530).jpg`. */
        fun conflictName(path: String, now: Long = System.currentTimeMillis()): String {
            val dir = path.substringBeforeLast('/', "")
            val name = path.substringAfterLast('/')
            val stamp = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date(now))
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfter(base, "")
            return join(dir, "$base (server $stamp)$ext")
        }

        private fun join(dir: String, name: String) = if (dir.isEmpty()) name else "$dir/$name"
    }
}
