package com.aiyu.findex.core.viewer

/** The drawing records DOC, XLS and PPT share (MS-ODRAW). PPT's own records have the same header. */
internal object OfficeArt {
    class Record(val type: Int, val instance: Int, val container: Boolean, val start: Int, val length: Int) {
        val end get() = start + length
    }

    /** The records that follow each other in [from, to); a cut one is shortened, not an error. */
    fun records(data: ByteArray, from: Int = 0, to: Int = data.size): Sequence<Record> = sequence {
        var at = from
        while (at >= 0 && at + 8 <= to) {
            val head = data.u16(at)
            val length = data.u32(at + 4).coerceAtMost((to - at - 8).toLong()).toInt()
            yield(Record(data.u16(at + 2), head shr 4, head and 0xF == 0xF, at + 8, length))
            at += 8 + length
        }
    }

    /** Every record below [from, to), parents before children. */
    fun walk(data: ByteArray, from: Int = 0, to: Int = data.size, depth: Int = 0, visit: (Record) -> Unit) {
        for (r in records(data, from, to)) {
            visit(r)
            if (r.container && depth < 32) walk(data, r.start, r.end, depth + 1, visit)
        }
    }

    private const val BSE = 0xF007
    fun isBlip(type: Int) = type in 0xF01A..0xF02A
    /** JPEG, PNG and DIB. The others are drawings Android can't decode. */
    private fun isBitmap(type: Int) = type == 0xF01D || type == 0xF01E || type == 0xF02A

    /** Where the picture's own bytes are inside a blip record, or null. */
    fun picture(data: ByteArray, r: Record): IntRange? {
        if (!isBitmap(r.type)) return null
        val skip = (if (r.instance and 1 == 1) 32 else 16) + 1
        return if (r.length > skip) r.start + skip until r.end else null
    }

    /** Offsets of the blip records in [from, to), also those kept inside a store entry. */
    fun blips(data: ByteArray, from: Int = 0, to: Int = data.size): List<Int> {
        val found = mutableListOf<Int>()
        walk(data, from, to) { r ->
            if (isBlip(r.type)) found += r.start - 8
            else if (r.type == BSE && r.length > 36) {
                val inner = r.start + 36 + data.u8(r.start + 33)
                records(data, inner, r.end).firstOrNull()?.takeIf { isBlip(it.type) }?.let { found += it.start - 8 }
            }
        }
        return found
    }

    /** For each store entry, in order: the offset of the picture record it holds itself, or -1. */
    fun stored(data: ByteArray): List<Int> {
        val found = mutableListOf<Int>()
        walk(data) { r ->
            if (r.type != BSE) return@walk
            val inner = if (r.length > 36) records(data, r.start + 36 + data.u8(r.start + 33), r.end).firstOrNull() else null
            found += if (inner != null && isBlip(inner.type)) inner.start - 8 else -1
        }
        return found
    }

    /** The pictures the shapes in [from, to) show, as their places in the store, counting from 0. */
    fun shown(data: ByteArray, from: Int = 0, to: Int = data.size): List<Int> {
        val found = mutableListOf<Int>()
        walk(data, from, to) { r ->
            // Property 0x104 is the picture of a shape, counting from 1.
            if (r.type == PROPERTIES) for (i in 0 until minOf(r.instance, r.length / 6)) {
                if (data.u16(r.start + i * 6) and 0x3FFF == 0x104) found += data.i32(r.start + i * 6 + 2) - 1
            }
        }
        return found
    }

    private const val PROPERTIES = 0xF00B

    /** For each store entry, in order: the offset of its picture in the delay stream, or -1. */
    fun delayed(data: ByteArray, from: Int = 0, to: Int = data.size): List<Long> {
        val found = mutableListOf<Long>()
        walk(data, from, to) { r -> if (r.type == BSE) found += if (r.length >= 36) data.u32(r.start + 28) else -1L }
        return found
    }
}
