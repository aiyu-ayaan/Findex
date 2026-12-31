package com.aiyu.findex.core.viewer

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TextDocumentsTest {
    private val docs = TextDocuments()
    private fun temp(bytes: ByteArray, ext: String = ".txt") = File.createTempFile("fdx", ext).apply { writeBytes(bytes); deleteOnExit() }

    @Test fun roundTripKeepsBomAndCrlf() = runBlocking {
        val f = temp(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "a\r\nb".toByteArray())
        val d = docs.load(f.path)
        assertEquals("a\nb", d.text)
        assertTrue(d.bom)
        assertEquals(SaveResult.Saved, docs.save(f.path, "x\ny", d))
        assertEquals("x\r\ny", f.readBytes().drop(3).toByteArray().decodeToString())
    }

    @Test fun latin1FallbackAndBinaryReject() = runBlocking {
        assertEquals(Charsets.ISO_8859_1, docs.load(temp(byteArrayOf(0x63, 0xE9.toByte())).path).charset)
        try { docs.load(temp(byteArrayOf(1, 0, 2)).path); error("expected") } catch (_: NotTextException) {}
    }

    @Test fun conflictWhenModified() = runBlocking {
        val f = temp("a".toByteArray())
        val d = docs.load(f.path)
        f.setLastModified(d.lastModified + 5000)
        assertEquals(SaveResult.Conflict, docs.save(f.path, "b", d))
    }

    @Test fun heavyTextOpensReadOnly() = runBlocking {
        suspend fun readOnly(text: String) = docs.load(temp(text.toByteArray()).path).readOnly
        assertTrue(!readOnly("a\n".repeat(TextDocuments.EDIT_LINES - 1)))
        assertTrue(readOnly("a\n".repeat(TextDocuments.EDIT_LINES + 1)))
        assertTrue(!readOnly("a".repeat(TextDocuments.EDIT_LINE_CHARS)))
        assertTrue(readOnly("x\n" + "a".repeat(TextDocuments.EDIT_LINE_CHARS + 1)))
        assertTrue(readOnly(("a".repeat(99) + "\n").repeat(TextDocuments.EDIT_LIMIT.toInt() / 100 + 1)))
    }

    @Test fun largeOrLongLineMarkdownAndCsvOpenReadOnly() = runBlocking {
        val largeBody = ("# heading\n" + "a".repeat(90) + "\n").repeat(TextDocuments.EDIT_LIMIT.toInt() / 100 + 1)
        val longLine = "a".repeat(TextDocuments.EDIT_LINE_CHARS + 1)
        assertTrue(docs.load(temp(largeBody.toByteArray(), ".md").path).readOnly)
        assertTrue(docs.load(temp(longLine.toByteArray(), ".md").path).readOnly)
        assertTrue(docs.load(temp(largeBody.toByteArray(), ".csv").path).readOnly)
        assertTrue(docs.load(temp("h1,h2\n$longLine,x".toByteArray(), ".csv").path).readOnly)
        assertTrue(!docs.load(temp("# small\nhello".toByteArray(), ".md").path).readOnly)
        assertTrue(!docs.load(temp("a,b\n1,2".toByteArray(), ".csv").path).readOnly)
    }
}
