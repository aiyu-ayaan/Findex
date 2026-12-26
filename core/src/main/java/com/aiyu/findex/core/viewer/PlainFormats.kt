package com.aiyu.findex.core.viewer

/** CSV and Markdown, for the reading view of the text viewer. */
object PlainFormats {
    private const val MAX_ROWS = 10_000

    fun parse(extension: String, text: String): ParsedDocument? = when (extension.lowercase()) {
        "csv", "tsv" -> csv(text)
        "md", "markdown" -> ParsedDocument(markdown(text))
        else -> null
    }

    /** RFC 4180 quoting; the separator is the one that occurs most in the first line. */
    fun csv(text: String): ParsedDocument {
        val firstLine = text.lineSequence().firstOrNull().orEmpty()
        val separator = listOf(',', ';', '\t', '|').maxBy { c -> firstLine.count { it == c } }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row += cell.toString(); cell.clear() }
        fun endRow() { endCell(); if (row.size > 1 || row[0].isNotEmpty()) rows += row; row = mutableListOf() }
        while (i < text.length && rows.size < MAX_ROWS) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                quoted && c == '"' -> quoted = false
                quoted -> cell.append(c)
                c == '"' && cell.isEmpty() -> quoted = true
                c == separator -> endCell()
                c == '\n' -> endRow()
                c != '\r' -> cell.append(c)
            }
            i++
        }
        val truncated = i < text.length
        if (!truncated && (cell.isNotEmpty() || row.isNotEmpty())) endRow()
        return ParsedDocument(if (rows.isEmpty()) emptyList() else listOf(DocBlock.Table(rows, header = true)), truncated)
    }

    private val HEADING = Regex("""^ {0,3}(#{1,6})\s+(.*?)\s*#*$""")
    private val ITEM = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
    private val RULE = Regex("""^ {0,3}([-*_])(\s*\1){2,}\s*$""")
    private val TABLE_RULE = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$""")
    private val FENCE = Regex("""^ {0,3}(```|~~~).*$""")

    /** shortcut: the common part of Markdown without images, footnotes or raw HTML; use a CommonMark library when that is not enough. */
    fun markdown(text: String): List<DocBlock> {
        val blocks = mutableListOf<DocBlock>()
        val lines = text.lines()
        val paragraph = mutableListOf<String>()
        fun flush() {
            if (paragraph.isNotEmpty()) blocks += DocBlock.Paragraph(inline(paragraph.joinToString(" ") { it.trim() }))
            paragraph.clear()
        }
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val fence = FENCE.find(line)?.groupValues?.get(1)
            val heading = HEADING.find(line)
            val item = ITEM.find(line)
            when {
                fence != null -> {
                    flush()
                    val end = (i + 1 until lines.size).firstOrNull { lines[it].trim().startsWith(fence) } ?: lines.size
                    blocks += DocBlock.Paragraph(listOf(DocSpan(lines.subList(i + 1, end).joinToString("\n"), code = true)), code = true)
                    i = end
                }
                line.isBlank() -> flush()
                heading != null -> {
                    flush()
                    blocks += DocBlock.Paragraph(inline(heading.groupValues[2]), heading = heading.groupValues[1].length)
                }
                RULE.matches(line) -> { flush(); blocks += DocBlock.Rule }
                item != null -> {
                    flush()
                    val (space, mark, body) = item.destructured
                    val box = when { body.startsWith("[ ] ") -> "☐"; body.startsWith("[x] ", true) -> "☑"; else -> null }
                    blocks += DocBlock.Paragraph(
                        inline(if (box != null) body.drop(4) else body),
                        marker = box ?: mark.takeIf { it[0].isDigit() } ?: "•",
                        indent = space.replace("\t", "    ").length / 2
                    )
                }
                line.trimStart().startsWith(">") -> {
                    flush()
                    blocks += DocBlock.Paragraph(inline(line.trimStart().removePrefix(">").trim()), quote = true)
                }
                "|" in line && lines.getOrNull(i + 1)?.let { "|" in it && TABLE_RULE.matches(it) } == true -> {
                    flush()
                    var end = i + 2
                    while (end < lines.size && "|" in lines[end]) end++
                    val rows = (listOf(line) + lines.subList(i + 2, end)).map { row ->
                        row.trim().removePrefix("|").removeSuffix("|").split(Regex("""(?<!\\)\|""")).map { c -> inline(c.trim()).joinToString("") { it.text } }
                    }
                    blocks += DocBlock.Table(rows, header = true)
                    i = end - 1
                }
                else -> paragraph += line
            }
            i++
        }
        flush()
        return blocks
    }

    private val INLINE = Regex("""\\([\\`*_{}\[\]()#+.!|>~-])|`([^`]+)`|!?\[([^\]]*)]\(([^)\s]+)[^)]*\)|\*\*(.+?)\*\*|__(.+?)__|\*([^*\s][^*]*)\*|(?<!\w)_([^_\s][^_]*)_(?!\w)""")

    internal fun inline(text: String): List<DocSpan> {
        val spans = mutableListOf<DocSpan>()
        var at = 0
        for (m in INLINE.findAll(text)) {
            if (m.range.first > at) spans += DocSpan(text.substring(at, m.range.first))
            val g = m.groupValues
            when {
                g[1].isNotEmpty() -> spans += DocSpan(g[1])
                g[2].isNotEmpty() -> spans += DocSpan(g[2], code = true)
                g[4].isNotEmpty() -> spans += DocSpan(g[3].ifEmpty { g[4] }, link = g[4])
                g[5].isNotEmpty() || g[6].isNotEmpty() -> spans += inline(g[5] + g[6]).map { it.copy(bold = true) }
                else -> spans += DocSpan(g[7] + g[8], italic = true)
            }
            at = m.range.last + 1
        }
        if (at < text.length) spans += DocSpan(text.substring(at))
        return spans
    }
}
