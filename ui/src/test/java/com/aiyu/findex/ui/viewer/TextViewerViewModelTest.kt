package com.aiyu.findex.ui.viewer

import com.aiyu.findex.core.viewer.TextDocuments
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class TextViewerViewModelTest {
    private val docs = TextDocuments()

    private fun temp(text: String, ext: String): File =
        File.createTempFile("fdx_vm_", ext).apply { writeText(text); deleteOnExit() }

    @Test fun largeMarkdownSkipsPreviewAndCachesChunks() = runBlocking {
        val largeMd = ("# Heading\n" + "**bold** text ".repeat(8) + "\n").repeat(TextDocuments.EDIT_LIMIT.toInt() / 100 + 1)
        val file = temp(largeMd, ".md")
        val loaded = loadTextViewer(file.path, docs) { _, _ ->
            fail("PlainFormats.parse must not run on read-only Markdown")
            null
        }
        assertTrue(loaded.state.doc.readOnly)
        assertNull(loaded.preview)
        assertNotNull(loaded.state.chunks)
        assertTrue(loaded.state.chunks!!.size > 1)
    }

    @Test fun longLineMarkdownSkipsPreviewAndCachesChunks() = runBlocking {
        val longLineMd = "**" + "a".repeat(TextDocuments.EDIT_LINE_CHARS + 10) + "**"
        val file = temp(longLineMd, ".md")
        val loaded = loadTextViewer(file.path, docs) { _, _ ->
            fail("PlainFormats.parse must not run on long-line Markdown")
            null
        }
        assertTrue(loaded.state.doc.readOnly)
        assertNull(loaded.preview)
        assertNotNull(loaded.state.chunks)
    }

    @Test fun largeCsvSkipsPreviewAndCachesChunks() = runBlocking {
        val largeCsv = "a,b,c\n" + "1,2,3\n".repeat(TextDocuments.EDIT_LIMIT.toInt() / 5 + 1)
        val file = temp(largeCsv, ".csv")
        val loaded = loadTextViewer(file.path, docs) { _, _ ->
            fail("PlainFormats.parse must not run on read-only CSV")
            null
        }
        assertTrue(loaded.state.doc.readOnly)
        assertNull(loaded.preview)
        assertNotNull(loaded.state.chunks)
        assertTrue(loaded.state.chunks!!.size > 1)
    }

    @Test fun longLineCsvSkipsPreviewAndCachesChunks() = runBlocking {
        val longRowCsv = "col1,col2\n" + "x".repeat(TextDocuments.EDIT_LINE_CHARS + 10) + ",y"
        val file = temp(longRowCsv, ".csv")
        val loaded = loadTextViewer(file.path, docs) { _, _ ->
            fail("PlainFormats.parse must not run on long-line CSV")
            null
        }
        assertTrue(loaded.state.doc.readOnly)
        assertNull(loaded.preview)
        assertNotNull(loaded.state.chunks)
    }

    @Test fun smallMarkdownAndCsvParsePreviewWithoutChunks() = runBlocking {
        val md = loadTextViewer(temp("# Title\nHello", ".md").path, docs)
        assertFalse(md.state.doc.readOnly)
        assertNull(md.state.chunks)
        assertNotNull(md.preview)
        assertEquals(2, md.preview!!.blocks.size)

        val csv = loadTextViewer(temp("a,b\n1,2", ".csv").path, docs)
        assertFalse(csv.state.doc.readOnly)
        assertNull(csv.state.chunks)
        assertNotNull(csv.preview)
        assertEquals(1, csv.preview!!.blocks.size)
    }

    @Test fun largePlainTextCachesChunksAndSmallPlainTextDoesNot() = runBlocking {
        val largeTxt = loadTextViewer(temp("a".repeat(TextDocuments.EDIT_LINE_CHARS + 5), ".txt").path, docs)
        assertTrue(largeTxt.state.doc.readOnly)
        assertNull(largeTxt.preview)
        assertNotNull(largeTxt.state.chunks)

        val smallTxt = loadTextViewer(temp("hello\nworld", ".txt").path, docs)
        assertFalse(smallTxt.state.doc.readOnly)
        assertNull(smallTxt.preview)
        assertNull(smallTxt.state.chunks)
    }
}
