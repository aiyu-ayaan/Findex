package com.aiyu.findex.core.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunksTest {
    private fun all(text: String) = TextChunks(text).let { c -> List(c.size) { c[it] } }

    @Test fun shortTextIsOneChunk() {
        assertEquals(listOf("a\nb"), all("a\nb"))
        assertEquals(emptyList<String>(), all(""))
    }

    @Test fun cutsAtLineEndsWithoutLosingLines() {
        val lines = List(1000) { if (it % 7 == 0) "" else "line $it" }
        val chunks = all(lines.joinToString("\n"))
        assertTrue(chunks.size > 1)
        assertEquals(lines, chunks.flatMap { it.split("\n") })
    }

    @Test fun cutsLongLinesButNotInsideACharacter() {
        val text = "a" + "\uD83D\uDE00".repeat(TextChunks.MAX_CHARS)
        val chunks = all(text)
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= TextChunks.MAX_CHARS && !it.first().isLowSurrogate() })
    }

    @Test fun exactMaxCharsLineFollowedByNewlineHasNoBlankChunk() {
        val exact = "a".repeat(TextChunks.MAX_CHARS)
        assertEquals(listOf(exact, "b"), all("$exact\nb"))
        assertEquals(listOf(exact), all("$exact\n"))
        assertEquals(listOf(exact, "", "b"), all("$exact\n\nb").flatMap { it.split("\n") })
        assertEquals(listOf(exact, exact, "b"), all("$exact$exact\nb"))
    }
}
