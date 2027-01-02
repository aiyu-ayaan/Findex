package com.aiyu.findex.core.operation

import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.aiyu.findex.core.db.FindexDatabase
import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.core.model.Conflict
import com.aiyu.findex.core.model.FailureReason
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.FileOperationException
import com.aiyu.findex.core.model.OperationProgress
import com.aiyu.findex.core.network.CredentialCipher
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.vault.VaultRepository
import com.aiyu.findex.core.vault.VaultSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Runs the real executor against the device file system and an in-memory Room database.
 * Every test works inside a private fake volume, so the recycle bin lands there and not on shared storage.
 */
@RunWith(AndroidJUnit4::class)
class FileOperationExecutorTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var volume: File
    private lateinit var db: FindexDatabase
    private lateinit var executor: FileOperationExecutor
    private val reports = mutableListOf<OperationProgress>()

    @Before fun setUp() {
        volume = File(target.cacheDir, "vol-${UUID.randomUUID()}").apply { mkdirs() }
        // trashDirFor() derives the volume root from the app's external files dir.
        val context = object : ContextWrapper(target) {
            override fun getExternalFilesDirs(type: String?): Array<File> = arrayOf(File(volume, "Android/data/test/files"))
        }
        db = Room.inMemoryDatabaseBuilder(target, FindexDatabase::class.java).build()
        val smb = SmbRepository(target, db.networkServerDao(), CredentialCipher())
        val session = VaultSession(target)
        executor = FileOperationExecutor(
            context, db.trashDao(), smb, db.pathIndexDao(),
            BatchRenamer(smb, db.pathIndexDao()), ImageTransformer(),
            VaultOperations(db.vaultDao(), session, VaultRepository(db.vaultDao(), session))
        )
    }

    @After fun tearDown() {
        db.close()
        volume.deleteRecursively()
    }

    private fun dir(path: String) = File(volume, path).apply { mkdirs() }
    private fun file(path: String, text: String = path) = File(volume, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun run(op: FileOperation) = runBlocking { executor.execute(op) { reports += it } }
    private fun failure(op: FileOperation): FailureReason {
        try { run(op) } catch (e: FileOperationException) { return e.reason }
        fail("expected a failure"); error("unreachable")
    }

    // region Name conflicts

    private fun tree() {
        file("a/tree/same.txt", "new"); file("a/tree/only-new.txt"); file("a/tree/sub/deep.txt", "new deep")
        file("b/tree/same.txt", "old"); file("b/tree/only-old.txt"); file("b/tree/sub/deep.txt", "old deep")
    }
    private fun text(path: String) = File(volume, path).readText()
    private fun choose(choice: Conflict) = mapOf(File(volume, "a/tree").path to choice)

    @Test fun copyMergesAndKeepsExistingFiles() {
        tree()
        run(FileOperation.Copy(listOf(File(volume, "a/tree").path), dir("b").path, choose(Conflict.MERGE)))
        assertEquals("old", text("b/tree/same.txt")); assertEquals("old deep", text("b/tree/sub/deep.txt"))
        assertTrue(File(volume, "b/tree/only-new.txt").exists()); assertTrue(File(volume, "b/tree/only-old.txt").exists())
        assertEquals(listOf("tree"), File(volume, "b").list()!!.toList())
    }

    @Test fun moveMergesAndReplacesFiles() {
        tree()
        run(FileOperation.Move(listOf(File(volume, "a/tree").path), dir("b").path, choose(Conflict.REPLACE)))
        assertEquals("new", text("b/tree/same.txt")); assertEquals("new deep", text("b/tree/sub/deep.txt"))
        assertTrue(File(volume, "b/tree/only-old.txt").exists())
        assertFalse(File(volume, "a/tree").exists())
    }

    @Test fun moveLeavesSkippedFilesInTheSource() {
        tree()
        run(FileOperation.Move(listOf(File(volume, "a/tree").path), dir("b").path, choose(Conflict.MERGE)))
        assertEquals("old", text("b/tree/same.txt")); assertEquals("new", text("a/tree/same.txt"))
        assertFalse(File(volume, "a/tree/only-new.txt").exists())
    }

    @Test fun copyReplacesAFileAndLeavesNoPart() {
        val src = file("a/x.txt", "new"); file("b/x.txt", "old")
        run(FileOperation.Copy(listOf(src.path), dir("b").path, mapOf(src.path to Conflict.REPLACE)))
        assertEquals("new", text("b/x.txt")); assertEquals(listOf("x.txt"), File(volume, "b").list()!!.toList())
        assertTrue(src.exists())
    }

    @Test fun aFileNeverReplacesAFolder() {
        val src = file("a/x", "file"); file("b/x/inside.txt")
        run(FileOperation.Move(listOf(src.path), dir("b").path, mapOf(src.path to Conflict.REPLACE)))
        assertTrue(File(volume, "b/x/inside.txt").exists()); assertEquals("file", text("b/x (1)"))
    }

    @Test fun replacingInTheSameFolderNumbersTheCopy() {
        val src = file("a/x.txt", "only")
        run(FileOperation.Copy(listOf(src.path), src.parent!!, mapOf(src.path to Conflict.REPLACE)))
        assertEquals("only", text("a/x.txt")); assertEquals("only", text("a/x (1).txt"))
    }

    // endregion

    // region Copy

    @Test fun copyFileKeepsContentAndDate() {
        val src = file("a/note.txt", "hello").apply { setLastModified(1_600_000_000_000) }
        val dest = dir("b")
        val touched = run(FileOperation.Copy(listOf(src.path), dest.path))
        val copy = File(dest, "note.txt")
        assertEquals("hello", copy.readText())
        assertEquals(1_600_000_000_000, copy.lastModified())
        assertTrue(src.exists())
        assertTrue(copy.absolutePath in touched)
    }

    @Test fun copyFolderRecursively() {
        file("a/tree/one.txt", "1")
        file("a/tree/sub/two.txt", "2")
        dir("a/tree/empty")
        val dest = dir("b")
        run(FileOperation.Copy(listOf(File(volume, "a/tree").path), dest.path))
        assertEquals("1", File(dest, "tree/one.txt").readText())
        assertEquals("2", File(dest, "tree/sub/two.txt").readText())
        assertTrue(File(dest, "tree/empty").isDirectory)
    }

    @Test fun copyNeverOverwritesExistingNames() {
        val src = file("a/photo.jpg", "new")
        file("b/photo.jpg", "old")
        file("b/photo (1).jpg", "older")
        run(FileOperation.Copy(listOf(src.path), File(volume, "b").path))
        assertEquals("old", File(volume, "b/photo.jpg").readText())
        assertEquals("older", File(volume, "b/photo (1).jpg").readText())
        assertEquals("new", File(volume, "b/photo (2).jpg").readText())
    }

    @Test fun copyKeepsArchiveSuffixWhole() {
        val src = file("a/backup.tar.gz", "x")
        file("b/backup.tar.gz", "y")
        run(FileOperation.Copy(listOf(src.path), File(volume, "b").path))
        assertTrue(File(volume, "b/backup (1).tar.gz").exists())
    }

    @Test fun copyIntoSameFolderMakesNumberedDuplicate() {
        val src = file("a/doc.pdf", "d")
        run(FileOperation.Copy(listOf(src.path), src.parent!!))
        assertEquals("d", File(volume, "a/doc (1).pdf").readText())
    }

    @Test fun copyFolderIntoItselfFails() {
        val folder = dir("a/tree")
        val inside = dir("a/tree/sub")
        assertEquals(FailureReason.INTO_ITSELF, failure(FileOperation.Copy(listOf(folder.path), inside.path)))
        assertEquals(FailureReason.INTO_ITSELF, failure(FileOperation.Copy(listOf(folder.path), folder.path)))
    }

    @Test fun missingSourcesAreSkipped() {
        val real = file("a/real.txt")
        run(FileOperation.Copy(listOf(File(volume, "a/gone.txt").path, real.path), dir("b").path))
        assertEquals(listOf("real.txt"), File(volume, "b").list()!!.toList())
    }

    @Test fun progressEndsComplete() {
        val src = file("a/big.bin").apply { writeBytes(ByteArray(3 * FileOperationExecutor.BUFFER_SIZE + 7)) }
        val op = FileOperation.Copy(listOf(src.path), dir("b").path)
        run(op)
        assertTrue(reports.first().isIndeterminate)
        val last = reports.last()
        assertTrue(last.isComplete)
        assertEquals(op.id, last.operationId)
        assertEquals(src.length(), last.totalBytes)
        assertEquals(1f, last.progressFraction)
    }

    @Test fun cancelledCopyLeavesNoPartialFile() = runBlocking {
        val src = file("a/huge.bin").apply { writeBytes(ByteArray(64 * 1024 * 1024)) }
        val dest = dir("b")
        val copy = File(dest, "huge.bin")
        val job = async(Dispatchers.IO) { executor.execute(FileOperation.Copy(listOf(src.path), dest.path)) {} }
        while (!copy.exists() && !job.isCompleted) delay(1)
        job.cancel()
        try { job.await() } catch (_: CancellationException) { }
        // Either the copy finished before the cancel landed, or nothing is left.
        assertTrue("half-copied file left behind", !copy.exists() || copy.length() == src.length())
    }

    // endregion

    // region Move

    @Test fun moveRenamesOnSameVolume() {
        val src = file("a/m.txt", "move me")
        val dest = dir("b")
        run(FileOperation.Move(listOf(src.path), dest.path))
        assertFalse(src.exists())
        assertEquals("move me", File(dest, "m.txt").readText())
    }

    @Test fun moveFolderWithChildren() {
        file("a/tree/x.txt", "x")
        file("a/tree/sub/y.txt", "y")
        run(FileOperation.Move(listOf(File(volume, "a/tree").path), dir("b").path))
        assertFalse(File(volume, "a/tree").exists())
        assertEquals("y", File(volume, "b/tree/sub/y.txt").readText())
    }

    @Test fun moveIntoOwnFolderIsNoOp() {
        val src = file("a/stay.txt", "s")
        run(FileOperation.Move(listOf(src.path), src.parent!!))
        assertEquals(listOf("stay.txt"), File(volume, "a").list()!!.toList())
    }

    @Test fun moveWithNameClashKeepsBoth() {
        val src = file("a/same.txt", "mine")
        file("b/same.txt", "theirs")
        run(FileOperation.Move(listOf(src.path), File(volume, "b").path))
        assertEquals("theirs", File(volume, "b/same.txt").readText())
        assertEquals("mine", File(volume, "b/same (1).txt").readText())
        assertFalse(src.exists())
    }

    @Test fun moveFolderIntoItselfFailsAndKeepsSource() {
        val folder = dir("a/tree").also { file("a/tree/k.txt") }
        assertEquals(FailureReason.INTO_ITSELF, failure(FileOperation.Move(listOf(folder.path), dir("a/tree/sub").path)))
        assertTrue(File(folder, "k.txt").exists())
    }

    // endregion

    // region Delete and recycle bin

    @Test fun deleteRemovesTreePermanently() {
        file("a/tree/x.txt")
        file("a/tree/sub/y.txt")
        val touched = run(FileOperation.Delete(listOf(File(volume, "a/tree").path)))
        assertFalse(File(volume, "a/tree").exists())
        assertTrue(File(volume, "a/tree/sub/y.txt").absolutePath in touched)
    }

    @Test fun trashMovesIntoBinAndRecordsRow() = runBlocking {
        val src = file("DCIM/pic.jpg", "pixels")
        val op = FileOperation.Trash(listOf(src.path))
        run(op)
        assertFalse(src.exists())
        val row = db.trashDao().all().single()
        assertEquals(src.absolutePath, row.originalPath)
        assertEquals(op.id, row.batchId)
        assertEquals(6L, row.size)
        val binned = File(row.trashPath)
        assertEquals(File(volume, FileOperationExecutor.TRASH_DIR).canonicalPath, binned.parentFile!!.canonicalPath)
        assertEquals("pixels", binned.readText())
        assertTrue(File(volume, "${FileOperationExecutor.TRASH_DIR}/.nomedia").exists())
    }

    @Test fun restorePutsFileBackAndDropsRow() = runBlocking {
        val src = file("Docs/cv.pdf", "cv")
        run(FileOperation.Trash(listOf(src.path)))
        val row = db.trashDao().all().single()
        File(volume, "Docs").deleteRecursively() // the original folder may be gone too
        run(FileOperation.Restore(listOf(row.id)))
        assertEquals("cv", src.readText())
        assertTrue(db.trashDao().all().isEmpty())
    }

    @Test fun restoreDoesNotOverwriteNewFileWithSameName() = runBlocking {
        val src = file("Docs/a.txt", "old")
        run(FileOperation.Trash(listOf(src.path)))
        file("Docs/a.txt", "new")
        run(FileOperation.Restore(listOf(db.trashDao().all().single().id)))
        assertEquals("new", File(volume, "Docs/a.txt").readText())
        assertEquals("old", File(volume, "Docs/a (1).txt").readText())
    }

    @Test fun restoreOfVanishedBinFileJustDropsRow() = runBlocking {
        val src = file("Docs/b.txt")
        run(FileOperation.Trash(listOf(src.path)))
        val row = db.trashDao().all().single()
        File(row.trashPath).delete()
        run(FileOperation.Restore(listOf(row.id)))
        assertFalse(src.exists())
        assertTrue(db.trashDao().all().isEmpty())
    }

    @Test fun trashingSomethingAlreadyInBinDeletesIt() = runBlocking {
        run(FileOperation.Trash(listOf(file("x.txt").path)))
        val binned = File(db.trashDao().all().single().trashPath)
        run(FileOperation.Trash(listOf(binned.path)))
        assertFalse(binned.exists())
        assertTrue(db.trashDao().all().isEmpty())
    }

    @Test fun deleteFromBinDropsRow() = runBlocking {
        run(FileOperation.Trash(listOf(file("y.txt").path)))
        val binned = db.trashDao().all().single().trashPath
        run(FileOperation.Delete(listOf(binned)))
        assertFalse(File(binned).exists())
        assertTrue(db.trashDao().all().isEmpty())
    }

    @Test fun cleanDeletesOnlyTargets() {
        val junk = file("cache/thumb.db")
        val keep = file("cache/keep.txt")
        run(FileOperation.Clean(listOf(junk.path)))
        assertFalse(junk.exists())
        assertTrue(keep.exists())
    }

    // endregion

    // region Archives

    private fun roundTrip(format: ArchiveFormat, password: String? = null) {
        file("src/a.txt", "alpha")
        file("src/sub/b.txt", "beta")
        val archive = File(volume, "out.${format.extension}")
        run(FileOperation.Compress(listOf(File(volume, "src").path), archive.path, password, format))
        assertTrue(archive.length() > 0)
        val out = dir("extracted")
        run(FileOperation.Extract(archive.path, out.path, password))
        assertEquals("alpha", File(out, "src/a.txt").readText())
        assertEquals("beta", File(out, "src/sub/b.txt").readText())
    }

    @Test fun zipRoundTrip() = roundTrip(ArchiveFormat.ZIP)
    @Test fun encryptedZipRoundTrip() = roundTrip(ArchiveFormat.ZIP, password = "s3cret")
    @Test fun sevenZipRoundTrip() = roundTrip(ArchiveFormat.SEVEN_Z)
    @Test fun tarRoundTrip() = roundTrip(ArchiveFormat.TAR)
    @Test fun tarGzRoundTrip() = roundTrip(ArchiveFormat.TAR_GZ)

    @Test fun wrongZipPasswordFailsAndLeavesNoFolder() {
        file("src/a.txt", "alpha")
        val archive = File(volume, "locked.zip")
        run(FileOperation.Compress(listOf(File(volume, "src").path), archive.path, "right", ArchiveFormat.ZIP))
        val out = File(volume, "never")
        assertEquals(FailureReason.WRONG_PASSWORD, failure(FileOperation.Extract(archive.path, out.path, "wrong")))
        assertFalse(out.exists())
    }

    @Test fun unknownArchiveIsUnsupported() {
        val bogus = file("notes.txt", "plain")
        assertEquals(FailureReason.UNSUPPORTED_ARCHIVE, failure(FileOperation.Extract(bogus.path, File(volume, "x").path, null)))
    }

    // endregion
}
