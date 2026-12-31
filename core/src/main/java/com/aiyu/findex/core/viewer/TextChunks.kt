package com.aiyu.findex.core.viewer

/** Cuts [text] into pieces that are laid out one at a time, since laying out a whole large file runs out of memory. */
class TextChunks(private val text: String) {
    private val ends: IntArray = buildList {
        var start = 0
        while (start < text.length) {
            val limit = minOf(start + MAX_CHARS, text.length)
            var end = start
            var lines = 0
            var i = start
            while (i < limit && lines < MAX_LINES) if (text[i++] == '\n') { end = i; lines++ }
            // The rest of the text fits, or a single line is longer than a chunk.
            if (i == text.length) {
                end = i
            } else if (end == start) {
                end = i
                // A line of exact MAX_CHARS followed by '\n' keeps its separator so the next chunk doesn't start blank.
                if (end < text.length && text[end] == '\n') end++
                else if (end < text.length && text[end].isLowSurrogate() && text[end - 1].isHighSurrogate()) end--
            }
            add(end)
            start = end
        }
    }.toIntArray()

    val size: Int get() = ends.size

    /** Without the line end that separates it from the next chunk. */
    operator fun get(index: Int): String = text.substring(if (index == 0) 0 else ends[index - 1], ends[index]).removeSuffix("\n")

    companion object {
        const val MAX_CHARS = 2000
        private const val MAX_LINES = 40
    }
}
