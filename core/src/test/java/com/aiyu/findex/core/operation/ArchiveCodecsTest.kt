package com.aiyu.findex.core.operation

import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.core.model.FailureReason
import com.aiyu.findex.core.model.FileOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import net.sf.sevenzipjbinding.SevenZipException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArchiveCodecsTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun sampleTree(): File = tmp.newFolder("photos").apply {
        File(this, "a.txt").writeText("alpha")
        File(this, "nested").mkdirs()
        File(this, "nested/b.bin").writeBytes(ByteArray(300_000) { it.toByte() })
    }

    private fun assertRoundTrip(format: ArchiveFormat, write: suspend (List<File>, File) -> Unit) = runBlocking {
        val src = sampleTree()
        val archive = File(tmp.root, "out.${format.extension}")
        write(listOf(src), archive)
        val dest = tmp.newFolder("dest-${format.name}")
        var total = -1L
        ArchiveCodecs.read(format, archive, dest, null, onTotal = { total = it }, onBytes = { _, _ -> })
        assertEquals("alpha", File(dest, "photos/a.txt").readText())
        assertEquals(300_000L, File(dest, "photos/nested/b.bin").length())
        assert(total > 0)
    }

    @Test fun sevenZipRoundTrip() = assertRoundTrip(ArchiveFormat.SEVEN_Z) { s, a -> ArchiveCodecs.write7z(s, a) { _, _ -> } }

    @Test fun tarRoundTrip() = assertRoundTrip(ArchiveFormat.TAR) { s, a -> ArchiveCodecs.writeTar(s, a, gzip = false) { _, _ -> } }

    @Test fun tarGzRoundTrip() = assertRoundTrip(ArchiveFormat.TAR_GZ) { s, a -> ArchiveCodecs.writeTar(s, a, gzip = true) { _, _ -> } }

    @Test fun rejectsZipSlip() {
        assertThrows(FileOperationException::class.java) { ArchiveCodecs.safeTarget(tmp.root, "../evil.txt") }
    }

    @Test fun detectsFormatsAndKeepsSuffixWhole() {
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.of("Backup.TGZ"))
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormat.of("x.tar.xz"))
        assertEquals(null, ArchiveFormat.of("notes.gz"))
        assertEquals("photos", ArchiveFormat.baseName("photos.tar.gz"))
        File(tmp.root, "a.tar.gz").createNewFile()
        assertEquals("a (1).tar.gz", uniqueTarget(tmp.root, "a.tar.gz").name)
    }

    @Test fun normalizeEntryPathHandlesNullBackslashesAndSlashes() {
        assertNull(ArchiveCodecs.normalizeEntryPath(null))
        assertNull(ArchiveCodecs.normalizeEntryPath(""))
        assertNull(ArchiveCodecs.normalizeEntryPath("///"))
        assertEquals("dir/sub/file.txt", ArchiveCodecs.normalizeEntryPath("\\dir\\sub\\file.txt\\"))
        assertEquals("nested/file.txt", ArchiveCodecs.normalizeEntryPath("/nested/file.txt/"))
    }

    @Test fun nativeOpenCallbackDetectsEncryptedHeadersWithoutPassword() {
        val noPass = ArchiveCodecs.NativeOpenCallback(null)
        assertThrows(SevenZipException::class.java) { noPass.cryptoGetTextPassword() }
        assertTrue(noPass.passwordRequested)

        val withPass = ArchiveCodecs.NativeOpenCallback("secret")
        assertEquals("secret", withPass.cryptoGetTextPassword())
        assertTrue(withPass.passwordRequested)
    }

    @Test fun mapOpenFailureDetectsEncryptedHeaderAndPasswordErrors() {
        val generic = SevenZipException("failed to open")
        assertEquals(
            FailureReason.WRONG_PASSWORD,
            ArchiveCodecs.mapOpenFailure(password = null, passwordRequested = true, e = generic).reason
        )
        assertEquals(
            FailureReason.WRONG_PASSWORD,
            ArchiveCodecs.mapOpenFailure(password = "wrong", passwordRequested = false, e = generic).reason
        )
        assertEquals(
            FailureReason.WRONG_PASSWORD,
            ArchiveCodecs.mapOpenFailure(password = null, passwordRequested = false, e = SevenZipException("No password was provided")).reason
        )
        assertEquals(
            FailureReason.UNSUPPORTED_ARCHIVE,
            ArchiveCodecs.mapOpenFailure(password = null, passwordRequested = false, e = generic).reason
        )
    }

    @Test fun mapExtractExceptionMapsCancellationToCancellationException() {
        val cancelledDirect = ArchiveCodecs.mapExtractException(
            SevenZipException("cancelled"),
            jobActive = true,
            isEncrypted = false
        )
        assertTrue(cancelledDirect is CancellationException)

        val cancelledWrapped = ArchiveCodecs.mapExtractException(
            SevenZipException("Extraction error", SevenZipException("cancelled")),
            jobActive = true,
            isEncrypted = true
        )
        assertTrue(cancelledWrapped is CancellationException)

        val cancelledByJob = ArchiveCodecs.mapExtractException(
            SevenZipException("HRESULT: 0x80004004"),
            jobActive = false,
            isEncrypted = false
        )
        assertTrue(cancelledByJob is CancellationException)

        val wrongPass = ArchiveCodecs.mapExtractException(
            SevenZipException("CRC failed"),
            jobActive = true,
            isEncrypted = true
        ) as FileOperationException
        assertEquals(FailureReason.WRONG_PASSWORD, wrongPass.reason)

        val unknown = ArchiveCodecs.mapExtractException(
            SevenZipException("Corrupt data"),
            jobActive = true,
            isEncrypted = false
        ) as FileOperationException
        assertEquals(FailureReason.UNKNOWN, unknown.reason)
    }

    @Test fun archivePreviewCacheKeyChangesWithLastModifiedAndLength() {
        val base = ArchiveBrowser.previewSlotName("/sdcard/a.zip", lastModified = 1000L, length = 500L, entryPath = "dir/doc.txt")
        val same = ArchiveBrowser.previewSlotName("/sdcard/a.zip", lastModified = 1000L, length = 500L, entryPath = "dir/doc.txt")
        val newer = ArchiveBrowser.previewSlotName("/sdcard/a.zip", lastModified = 2000L, length = 500L, entryPath = "dir/doc.txt")
        val resized = ArchiveBrowser.previewSlotName("/sdcard/a.zip", lastModified = 1000L, length = 600L, entryPath = "dir/doc.txt")
        assertEquals(base, same)
        assertNotEquals("Modified archive of same size must get new cache key", base, newer)
        assertNotEquals("Resized archive must get new cache key", base, resized)
    }
}
