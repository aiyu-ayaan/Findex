package com.aiyu.findex.core.viewer

import java.io.IOException
import java.nio.charset.Charset

/** The main text of a Word 97-2003 document (MS-DOC), found through its piece table. */
internal class DocReader(private val cfb: CompoundFile) {
    private val word = cfb.read("WordDocument")
    private val ansi = Charset.forName("windows-1252")

    private class Piece(val cp: Int, val end: Int, val fc: Int, val wide: Boolean)

    private class Paragraph(val from: Long, val to: Long, val style: Int, val inTable: Boolean, val rowEnd: Boolean, val list: Int, val level: Int)

    fun read(): ParsedDocument {
        if (word.u16(0) != 0xA5EC) throw IOException("not a Word document")
        val flags = word.u16(0x0A)
        if (flags and 0x100 != 0) throw IOException("encrypted document")
        // Word 6 and 95 lay the header out differently.
        if (word.u16(2) < 101) throw IOException("Word version too old")
        val table = cfb.read(if (flags and 0x200 != 0) "1Table" else "0Table")

        var at = 32
        at += 2 + word.u16(at) * 2
        val longs = at + 2
        at = longs + word.u16(at) * 4
        val length = word.i32(longs + 12)
        val pairs = word.u16(at)
        val first = at + 2
        fun part(index: Int): Pair<Int, Int> =
            if (index >= pairs) 0 to 0 else word.i32(first + index * 8) to word.i32(first + index * 8 + 4)

        val pieces = pieces(table, part(33))
        val paragraphs = paragraphs(table, part(13))
        val inline = inlinePictures()
        var next = 0

        val blocks = mutableListOf<DocBlock>()
        val text = StringBuilder()
        var rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        /** One entry per open field: true while in its instructions, which are not shown. */
        val fields = ArrayList<Boolean>()
        var truncated = false

        fun endTable() {
            if (row.isNotEmpty()) rows += row
            if (rows.any { r -> r.any { it.isNotEmpty() } }) blocks += DocBlock.Table(rows)
            rows = mutableListOf()
            row = mutableListOf()
        }

        fun endParagraph(properties: Paragraph?, cellMark: Boolean) {
            val value = text.toString()
            text.clear()
            if (properties?.inTable == true || cellMark) {
                if (properties?.rowEnd == true) {
                    rows += row
                    row = mutableListOf()
                    cell.clear()
                    return
                }
                if (value.isNotBlank()) cell.append(if (cell.isEmpty()) "" else "\n").append(value)
                if (cellMark) { row += cell.toString(); cell.clear() }
                return
            }
            if (rows.isNotEmpty() || row.isNotEmpty()) endTable()
            if (value.isBlank()) return
            // The first nine styles are always Heading 1 to 9.
            val heading = properties?.style?.takeIf { it in 1..9 }?.coerceAtMost(6) ?: 0
            val listed = heading == 0 && (properties?.list ?: 0) > 0
            blocks += DocBlock.Paragraph(listOf(DocSpan(value)), heading, if (listed) "•" else null, if (listed) properties!!.level else 0)
        }

        fun picture(block: DocBlock) {
            if (text.isNotBlank() && row.isEmpty() && cell.isEmpty()) endParagraph(null, false)
            blocks += block
        }

        read@ for (piece in pieces) {
            for (cp in piece.cp until minOf(piece.end, length)) {
                if (blocks.size >= MAX_BLOCKS || rows.size >= MAX_ROWS) { truncated = true; break@read }
                val offset = piece.fc.toLong() + (cp - piece.cp).toLong() * if (piece.wide) 2 else 1
                if (offset < 0 || offset + (if (piece.wide) 2 else 1) > word.size) { truncated = true; break@read }
                val c = if (piece.wide) word.u16(offset.toInt()).toChar() else String(word, offset.toInt(), 1, ansi)[0]
                when (c.code) {
                    0x13 -> fields.add(true)
                    0x14 -> if (fields.isNotEmpty()) fields[fields.lastIndex] = false
                    0x15 -> fields.removeLastOrNull()
                    else -> if (true !in fields) when (c.code) {
                        0x0D, 0x0C -> endParagraph(paragraphs.find(offset), false)
                        0x07 -> endParagraph(paragraphs.find(offset), true)
                        0x0B -> text.append('\n')
                        0x09 -> text.append('\t')
                        0x1E -> text.append('-')
                        0x01 -> inline.getOrNull(next)?.let { picture(it); next++ }
                        else -> if (c.code >= 0x20) text.append(c)
                    }
                }
            }
        }
        endParagraph(null, false)
        endTable()
        // What no character stood for, then the pictures floating over the page.
        blocks += inline.drop(next)
        val (from, size) = part(50)
        if (size > 0 && from >= 0 && from + size <= table.size) {
            OfficeArt.delayed(table, from, from + size).filter { it in 1 until word.size - 8 }
                .forEach { blocks += LegacyOffice.image("WordDocument", it) }
        }
        return ParsedDocument(blocks, truncated)
    }

    /** The text is stored in pieces, in the order the file was edited; this puts them in reading order. */
    private fun pieces(table: ByteArray, clx: Pair<Int, Int>): List<Piece> {
        var at = clx.first
        val end = minOf(table.size, clx.first + clx.second)
        while (at + 3 <= end && table.u8(at) == 1) at += 3 + table.u16(at + 1)
        if (at + 5 > end || table.u8(at) != 2) throw IOException("no text table")
        val count = (table.i32(at + 1) - 4) / 12
        val positions = at + 5
        val descriptors = positions + (count + 1) * 4
        return List(count) { i ->
            val fc = table.i32(descriptors + i * 8 + 2)
            val compressed = fc and 0x40000000 != 0
            Piece(
                table.i32(positions + i * 4), table.i32(positions + (i + 1) * 4),
                if (compressed) (fc and 0x3FFFFFFF) / 2 else fc, wide = !compressed
            )
        }
    }

    /** Paragraph properties by place in the file: the only way to tell a table row's end from an empty cell. */
    private fun paragraphs(table: ByteArray, plc: Pair<Int, Int>): List<Paragraph> {
        val (from, size) = plc
        if (size < 12 || from < 0 || from + size > table.size) return emptyList()
        val count = (size - 4) / 8
        val found = mutableListOf<Paragraph>()
        for (i in 0 until count) {
            val page = (table.i32(from + (count + 1) * 4 + i * 4) and 0x3FFFFF) * 512L
            if (page < 0 || page + 512 > word.size) continue
            val base = page.toInt()
            val runs = word.u8(base + 511)
            for (run in 0 until runs) {
                val entry = base + (runs + 1) * 4 + run * 13
                if (entry + 13 > base + 511) break
                var at = base + word.u8(entry) * 2
                var style = 0
                var inTable = false
                var rowEnd = false
                var list = 0
                var level = 0
                if (at > base) {
                    var bytes = word.u8(at) * 2 - 1
                    at += 1
                    if (bytes < 0) { bytes = word.u8(at) * 2; at += 1 }
                    val end = minOf(at + bytes, base + 511)
                    if (at + 2 <= end) style = word.u16(at)
                    at += 2
                    while (at + 3 <= end) {
                        val sprm = word.u16(at)
                        at += 2
                        when (sprm) {
                            0x2416 -> inTable = word.u8(at) != 0
                            0x2417 -> rowEnd = word.u8(at) != 0
                            0x460B -> list = word.u16(at)
                            0x260A -> level = word.u8(at).coerceAtMost(8)
                        }
                        at += when (sprm shr 13) {
                            0, 1 -> 1
                            2, 4, 5 -> 2
                            3 -> 4
                            7 -> 3
                            else -> if (sprm == 0xD608) word.u16(at) + 1 else word.u8(at) + 1
                        }
                    }
                }
                found += Paragraph(word.u32(base + run * 4), word.u32(base + (run + 1) * 4), style, inTable, rowEnd, list, level)
            }
        }
        return found.sortedBy { it.from }
    }

    private fun List<Paragraph>.find(fc: Long): Paragraph? {
        var i = binarySearch { it.from.compareTo(fc) }
        if (i < 0) i = -i - 2
        return getOrNull(i)?.takeIf { fc < it.to }
    }

    /** The Data stream holds the pictures that sit in the text, one after the other. */
    private fun inlinePictures(): List<DocBlock> {
        if ("Data" !in cfb) return emptyList()
        val data = cfb.read("Data")
        val found = mutableListOf<DocBlock>()
        var at = 0
        while (at + 68 <= data.size) {
            val length = data.i32(at)
            val header = data.u16(at + 4)
            if (length < header || header < 8 || length > data.size - at) break
            OfficeArt.blips(data, at + header, at + length).firstOrNull()?.let { found += LegacyOffice.image("Data", it.toLong()) }
            at += length
        }
        return found
    }

    private companion object {
        const val MAX_BLOCKS = 20_000
        const val MAX_ROWS = 5_000
    }
}
