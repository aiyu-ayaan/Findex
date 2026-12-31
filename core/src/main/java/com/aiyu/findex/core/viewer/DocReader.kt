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
        val tableName = if (flags and 0x200 != 0) "1Table" else "0Table"
        if (tableName !in cfb) throw IOException("missing $tableName")
        val tableSize = cfb.size(tableName)

        var at = 32
        at += 2 + word.u16(at) * 2
        val longs = at + 2
        at = longs + word.u16(at) * 4
        val length = word.i32(longs + 12)
        val pairs = word.u16(at)
        val first = at + 2
        fun part(index: Int): Pair<Int, Int> =
            if (index >= pairs) 0 to 0 else word.i32(first + index * 8) to word.i32(first + index * 8 + 4)

        val clxSlice = tableSlice(tableName, tableSize, part(33), clampToEnd = true) ?: throw IOException("no text table")
        val pieces = pieces(clxSlice)
        val paragraphs = tableSlice(tableName, tableSize, part(13))?.let(::paragraphs).orEmpty()
        val locations = tableSlice(tableName, tableSize, part(12))?.let(::pictureLocations).orEmpty()
        // Read floating picture offsets before scanning text so table slices are freed early.
        val delayedPictures = tableSlice(tableName, tableSize, part(50))?.let { dgg ->
            OfficeArt.delayed(dgg, 0, dgg.size).filter { it in 1 until word.size - 8 }
        }.orEmpty()
        val dataSize = if ("Data" in cfb) cfb.size("Data") else 0L

        val blocks = mutableListOf<DocBlock>()
        val text = StringBuilder()
        var rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        /** One entry per open field: true while in its instructions, which are not shown. */
        val fields = ArrayList<Boolean>()
        var chars = 0L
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
                if (blocks.size >= MAX_BLOCKS || rows.size >= MAX_ROWS || chars >= MAX_CHARS) { truncated = true; break@read }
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
                        0x0B -> { text.append('\n'); chars++ }
                        0x09 -> { text.append('\t'); chars++ }
                        0x1E -> { text.append('-'); chars++ }
                        0x01 -> locations.find(offset)?.let { inlinePicture(dataSize, it.value) }?.let(::picture)
                        else -> if (c.code >= 0x20) { text.append(c); chars++ }
                    }
                }
            }
        }
        endParagraph(null, false)
        endTable()
        // Then the pictures floating over the page.
        delayedPictures.forEach { blocks += LegacyOffice.image("WordDocument", it) }
        return ParsedDocument(blocks, truncated)
    }

    /** Reads only the needed slice of the table stream instead of holding up to 48 MB in memory. */
    private fun tableSlice(tableName: String, tableSize: Long, part: Pair<Int, Int>, clampToEnd: Boolean = false): ByteArray? {
        val (from, size) = part
        if (from < 0 || size <= 0 || from.toLong() >= tableSize) return null
        val available = tableSize - from.toLong()
        if (!clampToEnd && size.toLong() > available) return null
        val toRead = minOf(size.toLong(), available)
        if (toRead > MAX_TABLE_SLICE) throw IOException("document table too large")
        return cfb.read(tableName, from.toLong(), toRead.toInt())
    }

    /** The text is stored in pieces, in the order the file was edited; this puts them in reading order. */
    private fun pieces(clx: ByteArray): List<Piece> {
        var at = 0
        val end = clx.size
        while (at + 3 <= end && clx.u8(at) == 1) at += 3 + clx.u16(at + 1)
        if (at + 5 > end || clx.u8(at) != 2) throw IOException("no text table")
        val count = (clx.i32(at + 1) - 4) / 12
        // The number comes from the file: it must fit what is there before anything is made that large.
        if (count < 0 || count > (end - at - 9) / 12) throw IOException("damaged text table")
        val positions = at + 5
        val descriptors = positions + (count + 1) * 4
        return List(count) { i ->
            val fc = clx.i32(descriptors + i * 8 + 2)
            val compressed = fc and 0x40000000 != 0
            Piece(
                clx.i32(positions + i * 4), clx.i32(positions + (i + 1) * 4),
                if (compressed) (fc and 0x3FFFFFFF) / 2 else fc, wide = !compressed
            )
        }
    }

    private class Run(val from: Long, val to: Long, val value: Int)

    /** Each run of a formatting page (FKP): its place in the file, and the entry that describes it. */
    private fun runs(plc: ByteArray, entrySize: Int, visit: (Long, Long, Int, Int) -> Unit) {
        if (plc.size < 12) return
        val count = (plc.size - 4) / 8
        for (i in 0 until count) {
            val page = (plc.i32((count + 1) * 4 + i * 4) and 0x3FFFFF) * 512L
            if (page < 0 || page + 512 > word.size) continue
            val base = page.toInt()
            val runs = word.u8(base + 511)
            for (run in 0 until runs) {
                val entry = base + (runs + 1) * 4 + run * entrySize
                if (entry >= base + 511) break
                visit(word.u32(base + run * 4), word.u32(base + (run + 1) * 4), base, entry)
            }
        }
    }

    /** The properties in [from, to): each is a code and an operand whose size the code gives. */
    private fun sprms(from: Int, to: Int, visit: (Int, Int) -> Unit) {
        var at = from
        while (at + 3 <= to) {
            val sprm = word.u16(at)
            at += 2
            val size = when (sprm shr 13) {
                0, 1 -> 1
                2, 4, 5 -> 2
                3 -> 4
                7 -> 3
                else -> if (sprm == 0xD608) word.u16(at) + 1 else word.u8(at) + 1
            }
            if (at + size > to) break
            visit(sprm, at)
            at += size
        }
    }

    /** Paragraph properties by place in the file: the only way to tell a table row's end from an empty cell. */
    private fun paragraphs(plc: ByteArray): List<Paragraph> {
        val found = mutableListOf<Paragraph>()
        runs(plc, 13) { from, to, base, entry ->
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
                sprms(at + 2, end) { sprm, operand ->
                    when (sprm) {
                        0x2416 -> inTable = word.u8(operand) != 0
                        0x2417 -> rowEnd = word.u8(operand) != 0
                        0x460B -> list = word.u16(operand)
                        0x260A -> level = word.u8(operand).coerceAtMost(8)
                    }
                }
            }
            found += Paragraph(from, to, style, inTable, rowEnd, list, level)
        }
        return found.sortedBy { it.from }
    }

    /** Where in the Data stream the picture of each picture character is. */
    private fun pictureLocations(plc: ByteArray): List<Run> {
        val found = mutableListOf<Run>()
        runs(plc, 1) { from, to, base, entry ->
            val at = base + word.u8(entry) * 2
            if (at > base) sprms(at + 1, minOf(at + 1 + word.u8(at), base + 511)) { sprm, operand ->
                if (sprm == 0x6A03) found += Run(from, to, word.i32(operand))
            }
        }
        return found.sortedBy { it.from }
    }

    private fun List<Paragraph>.find(fc: Long): Paragraph? {
        var i = binarySearch { it.from.compareTo(fc) }
        if (i < 0) i = -i - 2
        return getOrNull(i)?.takeIf { fc < it.to }
    }

    @JvmName("findRun")
    private fun List<Run>.find(fc: Long): Run? {
        var i = binarySearch { it.from.compareTo(fc) }
        if (i < 0) i = -i - 2
        return getOrNull(i)?.takeIf { fc < it.to }
    }

    /** A drawn shape has a place in the Data stream too, but no picture there. */
    private fun inlinePicture(dataSize: Long, at: Int): DocBlock? {
        if (at < 0 || at.toLong() + 8L > dataSize) return null
        val picf = cfb.read("Data", at.toLong(), 8)
        if (picf.size < 8) return null
        val length = picf.i32(0)
        val header = picf.u16(4)
        if (header < 8 || length < header || at.toLong() + length.toLong() > dataSize) return null
        return firstBlipOffset(at.toLong() + header, at.toLong() + length)?.let { LegacyOffice.image("Data", it) }
    }

    /** Walks OfficeArt record headers in the Data stream without loading full image payloads into RAM. */
    private fun firstBlipOffset(from: Long, to: Long, depth: Int = 0): Long? {
        var pos = from
        while (pos >= 0L && pos + 8L <= to) {
            val hdr = cfb.read("Data", pos, 8)
            if (hdr.size < 8) return null
            val head = hdr.u16(0)
            val type = hdr.u16(2)
            val recLen = hdr.u32(4).coerceAtMost(to - pos - 8L)
            val start = pos + 8L
            val end = start + recLen
            if (OfficeArt.isBlip(type)) return pos
            if (type == 0xF007 && recLen > 36L) {
                val bse = cfb.read("Data", start, 36)
                if (bse.size == 36) {
                    val inner = start + 36L + bse.u8(33)
                    if (inner + 8L <= end) {
                        val innerHdr = cfb.read("Data", inner, 8)
                        if (innerHdr.size == 8 && OfficeArt.isBlip(innerHdr.u16(2))) return inner
                    }
                }
            }
            if ((head and 0xF == 0xF) && depth < 32) {
                firstBlipOffset(start, end, depth + 1)?.let { return it }
            }
            pos = end
        }
        return null
    }

    private companion object {
        const val MAX_BLOCKS = 20_000
        const val MAX_ROWS = 5_000
        const val MAX_CHARS = 8_000_000L
        const val MAX_TABLE_SLICE = 16L * 1024 * 1024
    }
}
