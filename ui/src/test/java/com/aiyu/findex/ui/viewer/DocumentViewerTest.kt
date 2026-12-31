package com.aiyu.findex.ui.viewer

import com.aiyu.findex.core.viewer.DocBlock
import com.aiyu.findex.core.viewer.DocSpan
import com.aiyu.findex.core.viewer.ParsedDocument
import com.aiyu.findex.core.viewer.TextChunks
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DocumentViewerTest {
    @Test fun loadOfficeDocumentCatchesRuntimeExceptionsAndRethrowsCancellation() {
        val runtimeFailure = loadOfficeDocument("/tmp/corrupt.docx") {
            throw IllegalArgumentException("MALFORMED zip entry name")
        }
        assertTrue(runtimeFailure.isFailure)
        assertTrue(runtimeFailure.exceptionOrNull() is IllegalArgumentException)

        val ioFailure = loadOfficeDocument("/tmp/missing.docx") {
            throw IOException("not found")
        }
        assertTrue(ioFailure.isFailure)

        assertThrows(CancellationException::class.java) {
            loadOfficeDocument("/tmp/cancel.docx") { throw CancellationException("cancelled") }
        }

        val ok = loadOfficeDocument("/tmp/ok.docx") { ParsedDocument(emptyList()) }
        assertTrue(ok.isSuccess)
    }

    @Test fun chunkParagraphKeepsShortParagraphUnchanged() {
        val block = DocBlock.Paragraph(listOf(DocSpan("Hello world")), heading = 1, marker = "•", indent = 1)
        assertEquals(listOf(block), chunkParagraph(block))
    }

    @Test fun chunkParagraphSplitsLongParagraphAndPreservesMarkerAndStyles() {
        val longText = "word ".repeat(2_000) // 10,000 chars
        val block = DocBlock.Paragraph(
            spans = listOf(DocSpan(longText, bold = true)),
            marker = "•",
            indent = 2,
            quote = true
        )
        val chunks = chunkParagraph(block, maxChars = 2_000)
        assertTrue("Expected multiple chunks, got ${chunks.size}", chunks.size >= 5)
        assertEquals("•", chunks.first().marker)
        assertTrue(chunks.drop(1).all { it.marker == null })
        assertTrue(chunks.all { it.indent == 2 && it.quote })
        assertTrue(chunks.all { chunk -> chunk.spans.sumOf { it.text.length } <= 2_000 })
        assertTrue(chunks.all { chunk -> chunk.spans.all { it.bold } })
        assertEquals(longText, chunks.joinToString("") { it.text })
    }

    @Test fun chunkParagraphNeverSplitsSurrogatePairsAndHandlesMultiSpans() {
        val emoji = "\uD83D\uDE00" // 2 UTF-16 code units
        val text = "a".repeat(9) + emoji + "b".repeat(15)
        val block = DocBlock.Paragraph(
            spans = listOf(
                DocSpan(text, italic = true),
                DocSpan("tail".repeat(5), link = "https://example.org")
            )
        )
        val chunks = chunkParagraph(block, maxChars = 10)
        assertTrue(chunks.size >= 4)
        for (chunk in chunks) {
            val s = chunk.text
            assertTrue(s.length <= 10)
            if (s.isNotEmpty()) {
                assertTrue("Chunk must not end with dangling high surrogate", !s.last().isHighSurrogate())
                assertTrue("Chunk must not start with dangling low surrogate", !s.first().isLowSurrogate())
            }
        }
        assertEquals(text + "tail".repeat(5), chunks.joinToString("") { it.text })
        assertEquals("https://example.org", chunks.last().spans.last().link)
    }

    @Test fun chunkParagraphSplitsHugeCodeBlockWithTextChunks() {
        val codeText = "val x = 1234567890\n".repeat(300) // ~5700 chars, 300 lines
        val block = DocBlock.Paragraph(listOf(DocSpan(codeText)), code = true)
        val chunks = chunkParagraph(block)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.code })
        assertTrue(chunks.all { it.text.length <= TextChunks.MAX_CHARS })
        assertNull(chunks.last().marker)
    }
}
