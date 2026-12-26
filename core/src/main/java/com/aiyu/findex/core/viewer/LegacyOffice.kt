package com.aiyu.findex.core.viewer

import java.io.ByteArrayOutputStream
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
    fun image(stream: String, offset: Long) = DocBlock.Image("$PREFIX$stream:$offset")

    /** A picture record that XLS cuts into pieces: each is a start and a length in [stream]. */
    fun image(stream: String, pieces: List<Pair<Int, Int>>) =
        DocBlock.Image("$PREFIX$stream:" + pieces.joinToString(",") { "${it.first}-${it.second}" })

    /** Reads only the picture, never the whole stream: several can be loading at once. */
    fun imageBytes(file: File, id: String, limit: Int): ByteArray? = CompoundFile(file).use { cfb ->
        val (stream, place) = id.removePrefix(PREFIX).split(':')
        val record = if ('-' in place) {
            val out = ByteArrayOutputStream()
            for (piece in place.split(',')) {
                val (at, length) = piece.split('-').map(String::toInt)
                if (out.size() + length > limit) return null
                out.write(cfb.read(stream, at.toLong(), length))
            }
            out.toByteArray()
        } else {
            val size = cfb.read(stream, place.toLong(), 8).u32(4)
            if (size > limit) return null
            cfb.read(stream, place.toLong(), size.toInt() + 8)
        }
        OfficeArt.records(record).firstOrNull()?.let { OfficeArt.picture(record, it) }
            ?.let { record.copyOfRange(it.first, it.last + 1) }
    }
}
