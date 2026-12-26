package com.aiyu.findex.core.viewer

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

internal fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF
internal fun ByteArray.u16(at: Int): Int = u8(at) or (u8(at + 1) shl 8)
internal fun ByteArray.i32(at: Int): Int = u16(at) or (u16(at + 2) shl 16)
internal fun ByteArray.u32(at: Int): Long = i32(at).toLong() and 0xFFFFFFFFL
internal fun ByteArray.i64(at: Int): Long = u32(at) or (u32(at + 4) shl 32)

/**
 * The container of DOC, XLS and PPT (MS-CFB): a small file system inside one file.
 * Sectors are read when asked for, so one picture does not cost the whole document.
 */
internal class CompoundFile(file: File) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    private val length = raf.length()
    private val sector: Int
    private val fat: IntArray
    private val miniFat: IntArray
    private val miniStream: Entry

    private class Entry(val start: Int, val size: Long, val mini: Boolean)

    /** Streams of the top level only: embedded objects keep streams with the same names further down. */
    private val entries = HashMap<String, Entry>()
    private val chains = HashMap<Entry, List<Int>>()

    init {
        try {
            val head = at(0, 512)
            if (!head.copyOf(8).contentEquals(MAGIC)) throw IOException("not an Office file")
            val shift = head.u16(0x1E)
            if (shift != 9 && shift != 12) throw IOException("bad sector size")
            sector = 1 shl shift

            val fatCount = head.i32(0x2C)
            if (fatCount < 0 || fatCount.toLong() * sector > length) throw IOException("bad allocation table")
            val fatSectors = ArrayList<Int>()
            for (i in 0 until minOf(fatCount, 109)) fatSectors += head.i32(0x4C + i * 4)
            var difat = head.i32(0x44)
            while (fatSectors.size < fatCount && difat >= 0) {
                val block = sectorBytes(difat)
                for (i in 0 until sector / 4 - 1) if (fatSectors.size < fatCount) fatSectors += block.i32(i * 4)
                difat = block.i32(sector - 4)
            }
            fat = table(fatSectors)

            val directory = read(Entry(head.i32(0x30), -1, mini = false), 0, MAX_STREAM)
            if (directory.size < 128) throw IOException("no directory")
            val cutoff = head.u32(0x38)
            fun entry(i: Int, mini: Boolean?): Entry {
                val at = i * 128
                val size = directory.u32(at + 120)
                return Entry(directory.i32(at + 116), size, mini ?: (size < cutoff))
            }
            miniStream = entry(0, mini = false)
            miniFat = table(chain(head.i32(0x3C), fat))

            val pending = ArrayList<Int>().apply { add(directory.i32(76)) }
            val seen = HashSet<Int>()
            while (pending.isNotEmpty()) {
                val i = pending.removeAt(pending.lastIndex)
                if (i < 0 || (i + 1) * 128 > directory.size || !seen.add(i)) continue
                val at = i * 128
                val name = String(directory, at, (directory.u16(at + 64) - 2).coerceIn(0, 62), Charsets.UTF_16LE)
                if (directory.u8(at + 66) == 2) entries[name] = entry(i, mini = null)
                pending += directory.i32(at + 68)
                pending += directory.i32(at + 72)
            }
        } catch (e: Exception) {
            raf.close()
            throw e as? IOException ?: IOException("damaged file", e)
        }
    }

    operator fun contains(name: String) = name in entries

    fun size(name: String): Long = entries[name]?.size ?: 0

    /** [length] bytes of a stream from [offset]; fewer when it ends before that. */
    fun read(name: String, offset: Long = 0, length: Int = MAX_STREAM): ByteArray =
        read(entries[name] ?: throw IOException("missing $name"), offset, length)

    private fun read(entry: Entry, offset: Long, wanted: Int): ByteArray {
        val unit = if (entry.mini) MINI else sector
        // A picture cut into many slices asks for the same stream again and again.
        val sectors = chains.getOrPut(entry) { chain(entry.start, if (entry.mini) miniFat else fat) }
        val total = if (entry.size < 0) sectors.size.toLong() * unit else minOf(entry.size, sectors.size.toLong() * unit)
        if (wanted == MAX_STREAM && total - offset > MAX_STREAM) throw IOException("document too large")
        val end = minOf(total, offset + wanted)
        val out = ByteArrayOutputStream()
        var at = offset
        while (at < end) {
            val s = sectors[(at / unit).toInt()]
            val skip = (at % unit).toInt()
            val n = minOf((unit - skip).toLong(), end - at).toInt()
            out.write(if (entry.mini) read(miniStream, s.toLong() * MINI + skip, n) else at((s + 1L) * sector + skip, n))
            at += n
        }
        return out.toByteArray()
    }

    private fun chain(start: Int, table: IntArray): List<Int> {
        val found = ArrayList<Int>()
        var s = start
        while (s >= 0 && s < table.size) {
            // Longer than the table means it runs in a circle.
            if (found.size >= table.size) throw IOException("damaged allocation table")
            found += s
            s = table[s]
        }
        return found
    }

    private fun table(sectors: List<Int>): IntArray {
        if (sectors.size.toLong() * sector > MAX_STREAM) throw IOException("document too large")
        val per = sector / 4
        val out = IntArray(sectors.size * per)
        sectors.forEachIndexed { i, s ->
            val block = sectorBytes(s)
            for (j in 0 until per) out[i * per + j] = block.i32(j * 4)
        }
        return out
    }

    private fun sectorBytes(s: Int) = at((s + 1L) * sector, sector)

    private fun at(position: Long, n: Int): ByteArray {
        if (position < 0 || position >= length) throw IOException("damaged file")
        // The last sector of a file may be cut short.
        val out = ByteArray(n)
        raf.seek(position)
        raf.readFully(out, 0, minOf(n.toLong(), length - position).toInt())
        return out
    }

    override fun close() = raf.close()

    companion object {
        val MAGIC = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        private const val MINI = 64
        /** shortcut: a stream is held in memory; larger documents open in another app. */
        const val MAX_STREAM = 48 * 1024 * 1024
    }
}
