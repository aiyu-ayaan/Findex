package com.aiyu.findex.core.viewer

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset

/** The BIFF records of an XLS workbook (MS-XLS). */
internal class XlsReader(private val cfb: CompoundFile) {
    private val stream = if ("Workbook" in cfb) "Workbook" else "Book"
    private val data = cfb.read(stream)
    private val ansi = Charset.forName("windows-1252")

    private class Record(val id: Int, val at: Int, val length: Int)

    private fun records(from: Int): Sequence<Record> = sequence {
        var at = from
        while (at >= 0 && at + 4 <= data.size) {
            val length = minOf(data.u16(at + 2), data.size - at - 4)
            yield(Record(data.u16(at), at + 4, length))
            at += 4 + length
        }
    }

    private fun Record.bytes() = data.copyOfRange(at, at + length)

    /** A string with a 16-bit length, as BIFF8 writes it; older files have no flag byte. */
    private fun string(at: Int, modern: Boolean): String {
        val count = data.u16(at)
        if (!modern) return String(data, at + 2, minOf(count, data.size - at - 2), ansi)
        val flags = data.u8(at + 2)
        var start = at + 3
        if (flags and 8 != 0) start += 2
        if (flags and 4 != 0) start += 4
        val wide = flags and 1 != 0
        return String(data, start, minOf(count * if (wide) 2 else 1, data.size - start), if (wide) Charsets.UTF_16LE else Charsets.ISO_8859_1)
    }

    /** The shared strings run over several records; a string cut in its characters repeats the flag byte. */
    private class Segments(private val parts: List<ByteArray>) {
        private var part = 0
        private var at = 0
        private fun next() { while (part < parts.size && at >= parts[part].size) { part++; at = 0 } }
        fun byte(): Int { next(); return parts[part].u8(at++) }
        fun short() = byte() or (byte() shl 8)
        fun int() = short() or (short() shl 16)
        fun skip(n: Int) { repeat(n) { byte() } }

        fun chars(count: Int, wide: Boolean): String {
            var isWide = wide
            val out = StringBuilder()
            while (out.length < count) {
                if (at >= parts[part].size) { next(); isWide = byte() and 1 != 0 }
                out.append(if (isWide) short().toChar() else byte().toChar())
            }
            return out.toString()
        }
    }

    private fun sharedStrings(parts: List<ByteArray>): List<String> {
        val out = mutableListOf<String>()
        if (parts.isEmpty()) return out
        val segments = Segments(parts)
        var chars = 0L
        segments.skip(4)
        val unique = segments.int()
        while (out.size < unique && chars <= MAX_CHARS) {
            val count = segments.short()
            val flags = segments.byte()
            val runs = if (flags and 8 != 0) segments.short() else 0
            val extra = if (flags and 4 != 0) segments.int() else 0
            val value = segments.chars(count, flags and 1 != 0)
            segments.skip(runs * 4 + extra)
            chars += value.length
            out += value
        }
        return out
    }

    /** The workbook's picture store is cut into records: where each part is. */
    private fun drawingParts(): List<Record> {
        val parts = mutableListOf<Record>()
        var inside = false
        for (r in records(0)) {
            if (r.id == EOF) break
            inside = r.id == DRAWING_GROUP || (inside && r.id == CONTINUE)
            if (inside) parts += r
        }
        return parts
    }

    private fun pictures(): List<DocBlock> {
        val parts = drawingParts()
        val joined = ByteArrayOutputStream().apply { parts.forEach { write(data, it.at, it.length) } }.toByteArray()
        return OfficeArt.blips(joined).map { offset ->
            val end = offset + 8L + joined.u32(offset + 4)
            val pieces = mutableListOf<Pair<Int, Int>>()
            var start = 0
            for (part in parts) {
                val from = maxOf(offset.toLong(), start.toLong())
                val to = minOf(end, (start + part.length).toLong())
                if (from < to) pieces += (part.at + (from - start).toInt()) to (to - from).toInt()
                start += part.length
            }
            LegacyOffice.image(stream, pieces)
        }
    }

    fun read(): ParsedDocument {
        val sheets = mutableListOf<Pair<String, Int>>()
        val formats = HashMap<Int, String>()
        val cellFormats = mutableListOf<Int>()
        val strings = mutableListOf<ByteArray>()
        var since1904 = false
        var modern = true
        var inStrings = false
        for (r in records(0)) {
            if (inStrings && r.id != CONTINUE) inStrings = false
            when (r.id) {
                BOF -> modern = data.u16(r.at) == 0x600
                FILEPASS -> throw IOException("encrypted workbook")
                DATEMODE -> since1904 = data.u16(r.at) == 1
                FORMAT -> if (modern) formats[data.u16(r.at)] = string(r.at + 2, true)
                XF -> cellFormats += data.u16(r.at + 2)
                SHEET -> if (data.u8(r.at + 5) == 0) {
                    val count = data.u8(r.at + 6)
                    val wide = modern && data.u8(r.at + 7) and 1 != 0
                    val start = r.at + if (modern) 8 else 7
                    val name = String(data, start, count * if (wide) 2 else 1, if (wide) Charsets.UTF_16LE else Charsets.ISO_8859_1)
                    sheets += name to data.i32(r.at)
                }
                SST -> { strings += r.bytes(); inStrings = true }
                CONTINUE -> if (inStrings) strings += r.bytes()
                EOF -> break
            }
        }
        val shared = sharedStrings(strings)
        val dates = cellFormats.indices.filterTo(HashSet()) { i ->
            val id = cellFormats[i]
            id in 14..22 || id in 45..47 || formats[id]?.let(OfficeDocuments::isDateFormat) == true
        }

        val blocks = mutableListOf<DocBlock>()
        var truncated = false
        var total = 0L
        for ((name, start) in sheets) {
            blocks += DocBlock.Section(sheet = name)
            val cells = java.util.TreeMap<Int, java.util.TreeMap<Int, String>>()
            fun put(row: Int, column: Int, value: String) {
                if (value.isEmpty()) return
                if (row >= MAX_ROWS || column >= MAX_COLUMNS || total > MAX_CHARS) { truncated = true; return }
                total += value.length
                cells.getOrPut(row) { java.util.TreeMap() }[column] = value
            }
            fun number(value: Double, style: Int) =
                if (style in dates) OfficeDocuments.formatDate(value, since1904) else OfficeDocuments.number(value.toString()).removeSuffix(".0")

            var depth = 0
            var pending: Pair<Int, Int>? = null
            for (r in records(start)) {
                if (r.id == BOF) { depth++; continue }
                if (r.id == EOF) { if (--depth <= 0) break else continue }
                // Charts inside a sheet are streams of their own.
                if (depth > 1 || r.length < 6) {
                    if (depth == 1 && r.id == STRING) pending?.let { put(it.first, it.second, string(r.at, modern)) }
                    continue
                }
                val row = data.u16(r.at)
                val column = data.u16(r.at + 2)
                val style = data.u16(r.at + 4)
                when (r.id) {
                    LABEL_SST -> put(row, column, shared.getOrNull(data.i32(r.at + 6)).orEmpty())
                    LABEL, RICH_LABEL -> put(row, column, string(r.at + 6, modern))
                    NUMBER -> put(row, column, number(Double.fromBits(data.i64(r.at + 6)), style))
                    RK -> put(row, column, number(rk(data.i32(r.at + 6)), style))
                    MULTIPLE_RK -> for (i in 0 until (r.length - 6) / 6) {
                        put(row, column + i, number(rk(data.i32(r.at + 6 + i * 6)), data.u16(r.at + 4 + i * 6)))
                    }
                    BOOL -> if (data.u8(r.at + 7) == 0) put(row, column, if (data.u8(r.at + 6) == 1) "TRUE" else "FALSE")
                    FORMULA -> if (data.u16(r.at + 12) == 0xFFFF) {
                        // Not a number: a string follows in its own record, or the result is a boolean or an error.
                        when (data.u8(r.at + 6)) {
                            0 -> pending = row to column
                            1 -> put(row, column, if (data.u8(r.at + 8) == 1) "TRUE" else "FALSE")
                        }
                    } else put(row, column, number(Double.fromBits(data.i64(r.at + 6)), style))
                    STRING -> pending?.let { put(it.first, it.second, string(r.at, modern)) }
                }
            }
            val rows = mutableListOf<List<String>>()
            var last = -1
            for ((index, row) in cells) {
                // Keep a gap, but not one of thousands of rows.
                if (last >= 0) repeat((index - last - 1).coerceIn(0, 3)) { rows += emptyList<String>() }
                last = index
                rows += List(row.lastKey() + 1) { row[it].orEmpty() }
            }
            if (rows.isNotEmpty()) blocks += DocBlock.Table(rows)
        }
        blocks += pictures()
        return ParsedDocument(blocks, truncated)
    }

    private fun rk(value: Int): Double {
        val n = if (value and 2 != 0) (value shr 2).toDouble() else Double.fromBits((value and 3.inv()).toLong() shl 32)
        return if (value and 1 != 0) n / 100 else n
    }

    private companion object {
        const val MAX_ROWS = 5_000
        const val MAX_COLUMNS = 100
        const val MAX_CHARS = 8_000_000L
        const val BOF = 0x809
        const val EOF = 0x0A
        const val FILEPASS = 0x2F
        const val DATEMODE = 0x22
        const val FORMAT = 0x41E
        const val XF = 0xE0
        const val SHEET = 0x85
        const val SST = 0xFC
        const val CONTINUE = 0x3C
        const val DRAWING_GROUP = 0xEB
        const val LABEL_SST = 0xFD
        const val LABEL = 0x204
        const val RICH_LABEL = 0xD6
        const val NUMBER = 0x203
        const val RK = 0x27E
        const val MULTIPLE_RK = 0xBD
        const val BOOL = 0x205
        const val FORMULA = 0x06
        const val STRING = 0x207
    }
}
