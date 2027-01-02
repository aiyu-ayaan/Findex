package com.aiyu.findex.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class IncomingFilesTest {

    @get:Rule val tmp = TemporaryFolder()

    @Test fun consecutiveCopiesStayIsolatedWithoutWipingPreviousOpenFile() {
        val cacheDir = tmp.newFolder("cache")
        val now = 1_000_000_000L

        val first = IncomingFiles.copyToCache(
            cacheDir = cacheDir,
            rawName = "doc.pdf",
            reportedSize = 5L,
            openStream = { ByteArrayInputStream("first".toByteArray()) },
            nowMs = now
        )
        val second = IncomingFiles.copyToCache(
            cacheDir = cacheDir,
            rawName = "doc.pdf",
            reportedSize = 6L,
            openStream = { ByteArrayInputStream("second".toByteArray()) },
            nowMs = now + 1000L
        )

        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first!!.absolutePath, second!!.absolutePath)
        assertTrue("First open file must still exist", first.isFile)
        assertEquals("first", first.readText())
        assertEquals("second", second.readText())
        assertTrue(IncomingFiles.isCopy(first))
        assertTrue(IncomingFiles.isCopy(second))
    }

    @Test fun prunesExpiredCacheSlotsOnly() {
        val cacheDir = tmp.newFolder("cache")
        val incomingRoot = File(cacheDir, "incoming").apply { mkdirs() }
        val staleSlot = File(incomingRoot, "stale").apply { mkdirs() }
        val staleFile = File(staleSlot, "old.txt").apply { writeText("old") }
        val now = 10_000_000_000L
        staleFile.setLastModified(now - IncomingFiles.MAX_AGE_MS - 10_000L)
        staleSlot.setLastModified(now - IncomingFiles.MAX_AGE_MS - 10_000L)

        val fresh = IncomingFiles.copyToCache(
            cacheDir = cacheDir,
            rawName = "fresh.txt",
            reportedSize = 5L,
            openStream = { ByteArrayInputStream("fresh".toByteArray()) },
            nowMs = now
        )

        assertNotNull(fresh)
        assertFalse("Stale slot should be pruned", staleSlot.exists())
        assertTrue(fresh!!.isFile)
    }

    @Test fun rejectsStreamExceedingMaxBytesAndCleansUp() {
        val cacheDir = tmp.newFolder("cache")
        val result = IncomingFiles.copyToCache(
            cacheDir = cacheDir,
            rawName = "huge.bin",
            reportedSize = null,
            openStream = { ByteArrayInputStream(ByteArray(1024)) },
            nowMs = 1_000_000_000L,
            maxBytes = 512L
        )
        assertNull(result)
        val remaining = File(cacheDir, "incoming").listFiles().orEmpty()
        assertTrue("No partial slot should remain after size-limit abort", remaining.isEmpty())
    }

    @Test fun rejectsReportedSizeOverLimitWithoutOpeningStream() {
        val cacheDir = tmp.newFolder("cache")
        var opened = false
        val result = IncomingFiles.copyToCache(
            cacheDir = cacheDir,
            rawName = "huge.bin",
            reportedSize = 1024L,
            openStream = {
                opened = true
                ByteArrayInputStream(ByteArray(1024))
            },
            nowMs = 1_000_000_000L,
            maxBytes = 512L
        )
        assertNull(result)
        assertFalse(opened)
    }

    @Test fun sanitizeNamePreventsTraversalAndBlankNames() {
        assertEquals("file", IncomingFiles.sanitizeName(null))
        assertEquals("file", IncomingFiles.sanitizeName("   "))
        assertEquals("file", IncomingFiles.sanitizeName("."))
        assertEquals("file", IncomingFiles.sanitizeName(".."))
        assertEquals("report.pdf", IncomingFiles.sanitizeName("folder/sub/report.pdf"))
    }

    @Test fun isCopyMatchesNestedSlotAndLegacyLayoutOnly() {
        val cacheDir = tmp.newFolder("cache")
        assertTrue(IncomingFiles.isCopy(File(cacheDir, "incoming/slot1/a.zip")))
        assertTrue(IncomingFiles.isCopy(File(cacheDir, "incoming/a.zip")))
        assertFalse(IncomingFiles.isCopy(File("/storage/emulated/0/Download/a.zip")))
    }

    @Test fun onlyAnUnchangedFileInSharedStorageIsOpenedInPlace() {
        val shared = tmp.newFolder("storage")
        val song = File(shared, "song.mp3").apply { writeText("12345") }
        val private = File(tmp.newFolder("data"), "song.mp3").apply { writeText("12345") }
        val root = shared.path + "/"

        assertEquals(song.path, IncomingFiles.sharedFile(song.path, 5L, root))
        assertNull(IncomingFiles.sharedFile(private.path, 5L, root))
        assertNull(IncomingFiles.sharedFile(song.path, 4L, root))
        assertNull(IncomingFiles.sharedFile(song.path + " (deleted)", 5L, root))
        assertNull(IncomingFiles.sharedFile(shared.path + "/", -1L, root))
    }
}
