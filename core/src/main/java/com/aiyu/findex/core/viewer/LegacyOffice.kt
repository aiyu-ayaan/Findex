package com.aiyu.findex.core.viewer

import java.io.File
import java.io.IOException

/**
 * DOC, XLS and PPT, read from content, not from the name.
 *
 * shortcut: text, tables, lists, headings and pictures. No character styles, no page layout, and a chart drawn
 * from cells shows only as those cells.
 */
internal object LegacyOffice {
    private const val PREFIX = "cfb:"

    /** XLS keeps its pictures in records that have to be joined first. */
    const val XLS_DRAWING = "xls-drawing"

    fun parse(file: File): ParsedDocument = CompoundFile(file).use { cfb ->
        try {
            when {
                "WordDocument" in cfb -> DocReader(cfb).read()
                "Workbook" in cfb || "Book" in cfb -> XlsReader(cfb).read()
                "PowerPoint Document" in cfb -> PptReader(cfb).read()
                // Among others, a password-protected DOCX, XLSX or PPTX.
                else -> throw IOException("unsupported or encrypted")
            }
        } catch (e: RuntimeException) {
            throw IOException("damaged document", e)
        }
    }

    fun isImage(id: String) = id.startsWith(PREFIX)

    /** A picture by its stream and the place of its record in it. */
    fun image(stream: String, offset: Long, description: String? = null) = DocBlock.Image("$PREFIX$stream:$offset", description)

    fun imageBytes(file: File, id: String, limit: Int): ByteArray? = CompoundFile(file).use { cfb ->
        val (stream, offset) = id.removePrefix(PREFIX).split(':').let { it[0] to it[1].toLong() }
        val drawing = if (stream == XLS_DRAWING) XlsReader(cfb).drawing() else null
        fun bytes(at: Long, n: Int) =
            drawing?.copyOfRange(at.toInt().coerceIn(0, drawing.size), (at + n).toInt().coerceIn(0, drawing.size))
                ?: cfb.read(stream, at, n)
        val head = bytes(offset, 8)
        val size = head.u32(4)
        if (size > limit) return null
        val record = bytes(offset, size.toInt() + 8)
        OfficeArt.records(record).firstOrNull()?.let { OfficeArt.picture(record, it) }
            ?.let { record.copyOfRange(it.first, it.last + 1) }
    }
}
