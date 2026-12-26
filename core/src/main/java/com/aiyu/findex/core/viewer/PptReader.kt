package com.aiyu.findex.core.viewer

import com.aiyu.findex.core.util.readUpTo
import java.io.File
import java.io.IOException
import java.util.zip.InflaterInputStream

/** The slides of a PPT presentation (MS-PPT). */
internal class PptReader(private val cfb: CompoundFile) {
    private val data = cfb.read("PowerPoint Document")

    /** Persist id to offset, as the newest save has it: older saves leave their records in the file. */
    private val persisted = HashMap<Int, Int>()
    private var documentId = 0

    private fun readEdits() {
        val user = cfb.read("Current User")
        if (user.u32(12) != PLAIN) throw IOException("encrypted presentation")
        var edit = user.i32(16)
        val seen = HashSet<Int>()
        while (edit > 0 && edit + 28 <= data.size && seen.add(edit)) {
            val directory = data.i32(edit + 20)
            if (documentId == 0) documentId = data.i32(edit + 24)
            val record = OfficeArt.records(data, directory).first()
            var at = record.start
            while (at + 4 <= record.end) {
                val entry = data.i32(at)
                at += 4
                var id = entry and 0xFFFFF
                repeat(entry ushr 20) {
                    if (at + 4 <= record.end) persisted.putIfAbsent(id++, data.i32(at))
                    at += 4
                }
            }
            edit = data.i32(edit + 16)
        }
    }

    private fun record(id: Int) = persisted[id]?.let { OfficeArt.records(data, it).firstOrNull() }

    private class Text(val type: Int, val value: String)

    private class Slide(val persistId: Int) {
        val outline = mutableListOf<Text>()
    }

    private fun text(r: OfficeArt.Record) =
        String(data, r.start, r.length, if (r.type == CHARS) Charsets.UTF_16LE else Charsets.ISO_8859_1)

    fun read(): ParsedDocument {
        readEdits()
        val document = record(documentId) ?: throw IOException("no document record")
        val slides = mutableListOf<Slide>()
        var pictures = emptyList<Long>()
        val objects = HashMap<Int, Int>()
        for (child in OfficeArt.records(data, document.start, document.end)) {
            if (child.type == SLIDE_LIST && child.instance == 0) {
                var type = 0
                for (r in OfficeArt.records(data, child.start, child.end)) when (r.type) {
                    SLIDE_PERSIST -> slides += Slide(data.i32(r.start))
                    // One entry per header, with or without text: slides point at them by number.
                    TEXT_HEADER -> { type = data.i32(r.start); slides.lastOrNull()?.outline?.add(Text(type, "")) }
                    CHARS, BYTES -> slides.lastOrNull()?.outline?.let { if (it.isNotEmpty()) it[it.lastIndex] = Text(type, text(r)) }
                }
            }
            if (child.type == DRAWING_GROUP) pictures = OfficeArt.delayed(data, child.start, child.end)
            // Embedded objects: the number a shape uses, and where the object is kept.
            if (child.type == OBJECT_LIST) OfficeArt.walk(data, child.start, child.end) { r ->
                if (r.type == OBJECT && r.length >= 20) objects[data.i32(r.start + 8)] = data.i32(r.start + 16)
            }
        }

        val blocks = mutableListOf<DocBlock>()
        val stored = cfb.size("Pictures")
        slides.forEachIndexed { index, slide ->
            blocks += DocBlock.Section(slide = index + 1)
            val container = record(slide.persistId) ?: return@forEachIndexed
            var type = 0
            // A shape that holds a readable object shows that instead of its preview picture.
            var handled = 0
            OfficeArt.walk(data, container.start, container.end) { r ->
                if (r.start < handled) return@walk
                when (r.type) {
                    SHAPE -> {
                        var found = emptyList<DocBlock>()
                        OfficeArt.walk(data, r.start, r.end) { inner ->
                            if (inner.type == OBJECT_REF) found = objects[data.i32(inner.start)]?.let(::embedded).orEmpty()
                        }
                        if (found.isNotEmpty()) { blocks += found; handled = r.end }
                    }
                    TEXT_HEADER -> type = data.i32(r.start)
                    CHARS, BYTES -> add(blocks, type, text(r))
                    OUTLINE_REF -> slide.outline.getOrNull(data.i32(r.start))?.let { add(blocks, it.type, it.value) }
                    PROPERTIES -> for (i in 0 until minOf(r.instance, r.length / 6)) {
                        // Property 0x104 is the picture's place in the store, counting from 1.
                        if (data.u16(r.start + i * 6) and 0x3FFF != 0x104) continue
                        val offset = pictures.getOrNull(data.i32(r.start + i * 6 + 2) - 1) ?: continue
                        if (offset in 0 until stored) blocks += LegacyOffice.image("Pictures", offset)
                    }
                }
            }
        }
        return ParsedDocument(blocks)
    }

    /** The numbers inside an embedded sheet or chart; empty when it is something else. */
    private fun embedded(id: Int): List<DocBlock> {
        val record = record(id)?.takeIf { it.type == OBJECT_STORAGE } ?: return emptyList()
        return try {
            val raw = data.copyOfRange(record.start, record.end)
            val bytes = if (record.instance == 1) InflaterInputStream(raw.inputStream(4, raw.size - 4)).readUpTo(CompoundFile.MAX_STREAM) else raw
            val file = File.createTempFile("object", ".bin")
            try {
                file.writeBytes(bytes)
                CompoundFile(file).use { inner ->
                    when {
                        "Workbook" in inner -> XlsReader(inner).read().blocks.filterIsInstance<DocBlock.Table>()
                        "package_stream" in inner -> OfficeDocuments.openDocumentTables(inner.read("package_stream"))
                        else -> emptyList()
                    }
                }
            } finally {
                file.delete()
            }
        } catch (_: IOException) {
            emptyList()
        } catch (_: RuntimeException) {
            emptyList() // a damaged object costs only itself
        }
    }

    private fun add(blocks: MutableList<DocBlock>, type: Int, value: String) {
        val heading = if (type == 0 || type == 6) 2 else 0
        // A return ends a paragraph, a vertical tab only a line.
        value.split('\r').map { it.replace('\u000B', '\n').trimEnd('\u0000') }.filter { it.isNotBlank() && it != "*" }
            .forEach { blocks += DocBlock.Paragraph(listOf(DocSpan(it)), heading) }
    }

    private companion object {
        const val PLAIN = 0xE391C05FL
        const val SLIDE_LIST = 0x0FF0
        const val SLIDE_PERSIST = 0x03F3
        const val DRAWING_GROUP = 0x040B
        const val TEXT_HEADER = 0x0F9F
        const val CHARS = 0x0FA0
        const val BYTES = 0x0FA8
        const val OUTLINE_REF = 0x0F9E
        const val PROPERTIES = 0xF00B
        const val SHAPE = 0xF004
        const val OBJECT_LIST = 0x0409
        const val OBJECT = 0x0FC3
        const val OBJECT_REF = 0x0BC1
        const val OBJECT_STORAGE = 0x1011
    }
}
