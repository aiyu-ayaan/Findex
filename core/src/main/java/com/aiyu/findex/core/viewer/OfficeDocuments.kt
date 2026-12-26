package com.aiyu.findex.core.viewer

import com.aiyu.findex.core.util.secureSaxFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.zip.ZipFile

/**
 * Text and tables of DOCX, XLSX and PPTX files, read straight from their zipped XML.
 * shortcut: no images, charts, page layout or formulas; use a rendering engine when the preview must look like the original.
 */
object OfficeDocuments {
    val EXTENSIONS = setOf("docx", "xlsx", "pptx")

    private const val MAX_BLOCKS = 20_000
    private const val MAX_ROWS = 5_000
    private const val MAX_COLUMNS = 100
    private const val MAX_CHARS = 8_000_000L
    /** One part of a document, unpacked. A small zip can unpack to gigabytes. */
    private const val MAX_PART_BYTES = 128L * 1024 * 1024

    /** Ends the parsing early, keeping what was read. */
    private class EnoughException : SAXException("enough")

    @Throws(IOException::class)
    fun parse(file: File, extension: String = file.extension): ParsedDocument = try {
        ZipFile(file).use { zip ->
            when (extension.lowercase()) {
                "docx" -> text(zip, listOf("word/document.xml"), slides = false)
                "pptx" -> text(zip, parts(zip, "ppt/presentation.xml", "sldId").map { it.second }, slides = true)
                "xlsx" -> workbook(zip)
                else -> throw IOException("unsupported: $extension")
            }
        }
    } catch (e: SAXException) {
        throw IOException(e)
    }

    // region XML

    private class CappedStream(source: InputStream) : FilterInputStream(source) {
        private var left = MAX_PART_BYTES
        private fun count(n: Int): Int {
            if (n > 0) left -= n
            if (left < 0) throw IOException("document part too large")
            return n
        }
        override fun read(): Int = super.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
    }

    private abstract class Handler : DefaultHandler() {
        abstract fun start(name: String, a: Attributes)
        open fun end(name: String) {}
        // Never load anything a document points to.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
        override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) = start(qName.substringAfter(':'), a)
        override fun endElement(uri: String?, localName: String?, qName: String) = end(qName.substringAfter(':'))
    }

    /** By name without the prefix: writers are free to pick prefixes. */
    private fun Attributes.named(name: String): String? =
        (0 until length).firstOrNull { getQName(it).substringAfter(':') == name }?.let(::getValue)

    /** [required] parts fail the whole document; others are skipped when missing. @return false when [handler] stopped early. */
    private fun ZipFile.read(path: String, handler: Handler, required: Boolean = false): Boolean {
        val entry = getEntry(path) ?: if (required) throw IOException("missing $path") else return true
        return try {
            CappedStream(getInputStream(entry)).use { secureSaxFactory().newSAXParser().parse(it, handler) }
            true
        } catch (_: EnoughException) {
            false
        }
    }

    /** The slides or sheets that [index] lists as [element], in order: name to path inside the zip. */
    private fun parts(zip: ZipFile, index: String, element: String): List<Pair<String, String>> {
        val folder = index.substringBeforeLast('/')
        val targets = HashMap<String, String>()
        zip.read("$folder/_rels/${index.substringAfterLast('/')}.rels", object : Handler() {
            override fun start(name: String, a: Attributes) {
                if (name != "Relationship") return
                val target = a.getValue("Target") ?: return
                targets[a.getValue("Id") ?: return] = if (target.startsWith("/")) target.drop(1) else "$folder/$target"
            }
        }, required = true)
        val found = mutableListOf<Pair<String, String>>()
        zip.read(index, object : Handler() {
            override fun start(name: String, a: Attributes) {
                if (name != element) return
                // <p:sldId id="256" r:id="rId2">: the prefixed one is the reference.
                val ref = (0 until a.length).firstOrNull { a.getQName(it).endsWith(":id") }?.let(a::getValue)
                targets[ref]?.let { found += a.getValue("name").orEmpty() to it }
            }
        }, required = true)
        return found
    }

    // endregion

    // region DOCX and PPTX: both are paragraphs "p" of runs "r" with text "t", and tables "tbl", "tr", "tc"

    private fun text(zip: ZipFile, paths: List<String>, slides: Boolean): ParsedDocument {
        val blocks = mutableListOf<DocBlock>()
        paths.forEachIndexed { index, path ->
            if (slides) blocks += DocBlock.Section(slide = index + 1)
            if (!zip.read(path, TextHandler(blocks), required = !slides)) return ParsedDocument(blocks, truncated = true)
        }
        return ParsedDocument(blocks)
    }

    private val HEADING_STYLE = Regex("""(?i)^heading\s?([1-6])$""")

    private class TextHandler(private val blocks: MutableList<DocBlock>) : Handler() {
        private var spans = mutableListOf<DocSpan>()
        private var heading = 0
        private var listLevel = -1
        private var slideTitle = false
        private var bold = false
        private var italic = false
        private var inRun = false
        private var inRunProperties = false
        private var inText = false
        private val text = StringBuilder()
        private var chars = 0L
        /** Inside a copy of the content for older apps. */
        private var fallback = 0

        /** Nested tables end up as text in the cell around them. */
        private var tables = 0
        private var rows = mutableListOf<List<String>>()
        private var row = mutableListOf<String>()
        private var cell = mutableListOf<String>()

        private fun Attributes.isOn() = named("val") !in setOf("0", "false", "off", "none")

        override fun start(name: String, a: Attributes) {
            if (name == "Fallback") fallback++
            if (fallback > 0) return
            when (name) {
                "sp" -> slideTitle = false
                "ph" -> slideTitle = a.getValue("type") in setOf("title", "ctrTitle")
                // A text box sits inside a paragraph: keep what that one already said.
                "p" -> { if (spans.isNotEmpty()) endParagraph(); heading = if (slideTitle) 2 else 0; listLevel = -1 }
                "pStyle" -> a.named("val")?.let { style ->
                    heading = HEADING_STYLE.find(style)?.groupValues?.get(1)?.toInt() ?: if (style == "Title") 1 else heading
                }
                "outlineLvl" -> a.named("val")?.toIntOrNull()?.let { if (it in 0..5) heading = it + 1 }
                "numPr" -> listLevel = 0
                "numId" -> if (a.named("val") == "0") listLevel = -1 // turns the list of the style off
                "ilvl" -> listLevel = a.named("val")?.toIntOrNull()?.coerceIn(0, 8) ?: 0
                "r" -> { inRun = true; bold = false; italic = false }
                "rPr" -> {
                    inRunProperties = true
                    bold = a.getValue("b") == "1"
                    italic = a.getValue("i") == "1"
                }
                "b" -> if (inRunProperties) bold = a.isOn()
                "i" -> if (inRunProperties) italic = a.isOn()
                "t" -> { inText = true; text.clear() }
                "tab" -> if (inRun) addSpan("\t") // outside a run it is a tab stop
                "br", "cr" -> addSpan("\n")
                "tbl" -> if (tables++ == 0) rows = mutableListOf()
                "tr" -> if (tables == 1) row = mutableListOf()
                "tc" -> if (tables == 1) cell = mutableListOf()
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (inText) text.append(ch, start, length)
        }

        private fun addSpan(value: String) {
            if (value.isEmpty()) return
            chars += value.length
            val last = spans.lastOrNull()
            if (last != null && last.bold == bold && last.italic == italic) spans[spans.lastIndex] = last.copy(text = last.text + value)
            else spans += DocSpan(value, bold, italic)
        }

        override fun end(name: String) {
            if (name == "Fallback") fallback--
            if (fallback > 0) return
            when (name) {
                "r" -> inRun = false
                "rPr" -> inRunProperties = false
                "t" -> { inText = false; addSpan(text.toString()) }
                "p" -> endParagraph()
                "tc" -> if (tables == 1) row += cell.joinToString("\n").trim()
                "tr" -> if (tables == 1) { rows += row; if (rows.size >= MAX_ROWS) { endTable(); throw EnoughException() } }
                "tbl" -> if (--tables == 0) endTable()
            }
            if (blocks.size >= MAX_BLOCKS || chars > MAX_CHARS) throw EnoughException()
        }

        private fun endTable() {
            if (rows.any { r -> r.any { it.isNotEmpty() } }) blocks += DocBlock.Table(rows)
        }

        private fun endParagraph() {
            val value = spans
            spans = mutableListOf()
            if (value.all { it.text.isBlank() }) return
            if (tables > 0) cell += value.joinToString("") { it.text }
            else {
                // A numbered heading is not a bullet point.
                val level = if (heading > 0) -1 else listLevel
                blocks += DocBlock.Paragraph(value, heading, if (level >= 0) "•" else null, level.coerceAtLeast(0))
            }
        }
    }

    // endregion

    // region XLSX

    private fun workbook(zip: ZipFile): ParsedDocument {
        val sheets = parts(zip, "xl/workbook.xml", "sheet")
        val shared = SharedStrings().also { zip.read("xl/sharedStrings.xml", it) }.values
        val dates = DateStyles().also { zip.read("xl/styles.xml", it) }.dateStyles()
        var since1904 = false
        zip.read("xl/workbook.xml", object : Handler() {
            override fun start(name: String, a: Attributes) { if (name == "workbookPr") since1904 = a.getValue("date1904") in setOf("1", "true") }
        })
        val blocks = mutableListOf<DocBlock>()
        var truncated = false
        for ((name, path) in sheets) {
            blocks += DocBlock.Section(sheet = name)
            val sheet = SheetHandler(shared, dates, since1904)
            if (!zip.read(path, sheet) || sheet.cut) truncated = true
            if (sheet.rows.isNotEmpty()) blocks += DocBlock.Table(sheet.rows)
        }
        return ParsedDocument(blocks, truncated)
    }

    private class SharedStrings : Handler() {
        val values = mutableListOf<String>()
        private val text = StringBuilder()
        private var inText = false
        private var phonetic = false
        private var chars = 0L
        override fun start(name: String, a: Attributes) {
            when (name) { "si" -> text.clear(); "rPh" -> phonetic = true; "t" -> inText = !phonetic }
        }
        override fun characters(ch: CharArray, start: Int, length: Int) { if (inText) text.append(ch, start, length) }
        override fun end(name: String) {
            when (name) {
                "si" -> { values += text.toString(); chars += text.length; if (chars > MAX_CHARS) throw EnoughException() }
                "rPh" -> phonetic = false
                "t" -> inText = false
            }
        }
    }

    /** Dates are plain numbers in a sheet; only the cell's number format tells. */
    private class DateStyles : Handler() {
        private val custom = HashSet<Int>()
        private val cellFormats = mutableListOf<Int>()
        private var inCellFormats = false
        override fun start(name: String, a: Attributes) {
            when (name) {
                "numFmt" -> if (isDateFormat(a.getValue("formatCode").orEmpty())) a.getValue("numFmtId")?.toIntOrNull()?.let(custom::add)
                "cellXfs" -> inCellFormats = true
                "xf" -> if (inCellFormats) cellFormats += a.getValue("numFmtId")?.toIntOrNull() ?: 0
            }
        }
        override fun end(name: String) { if (name == "cellXfs") inCellFormats = false }
        fun dateStyles(): Set<Int> = cellFormats.indices.filterTo(HashSet()) { cellFormats[it].let { id -> id in 14..22 || id in 45..47 || id in custom } }
    }

    /** Ignores quoted text, escapes and [Red]-like sections, which may contain the same letters. */
    internal fun isDateFormat(code: String): Boolean =
        code.replace(Regex(""""[^"]*"|\\.|_.|\[[^\]]*]"""), "").substringBefore(';').any { it in "ymdhsYMDHS" }

    internal fun formatDate(serial: Double, since1904: Boolean): String {
        if (serial < 0 || serial > 2_958_466) return number(serial.toString())
        val seconds = Math.round((serial % 1) * 86_400)
        val days = serial.toLong()
        if (days == 0L && !since1904) return LocalDate.EPOCH.atStartOfDay().plusSeconds(seconds).toLocalTime().toString()
        // Excel counts a 29 February 1900 that never was; from March 1900 on, this start day makes up for it.
        val start = if (since1904) LocalDate.of(1904, 1, 1) else if (days < 60) LocalDate.of(1899, 12, 31) else LocalDate.of(1899, 12, 30)
        val time: LocalDateTime = start.plusDays(days).atStartOfDay().plusSeconds(seconds)
        return if (seconds == 0L) time.toLocalDate().toString() else time.toString().replace('T', ' ')
    }

    /** 0.1 + 0.2 is stored as 0.30000000000000004: show at most 15 digits, as spreadsheets do. */
    internal fun number(raw: String): String = raw.toBigDecimalOrNull()
        ?.takeIf { it.scale() in -20..400 }
        ?.round(java.math.MathContext(15))?.stripTrailingZeros()?.let { if (it.scale() in -20..20) it.toPlainString() else it.toString() } ?: raw

    private class SheetHandler(private val shared: List<String>, private val dates: Set<Int>, private val since1904: Boolean) : Handler() {
        val rows = mutableListOf<List<String>>()
        var cut = false
        private var row = mutableListOf<String>()
        private var column = 0
        private var lastRow = 0
        private var type: String? = null
        private var style = 0
        private var inValue = false
        private val value = StringBuilder()
        private var chars = 0L

        override fun start(name: String, a: Attributes) {
            when (name) {
                "row" -> {
                    // Empty rows are left out of the file; keep a gap, but not one of a million rows.
                    val number = a.getValue("r")?.toIntOrNull() ?: (rows.size + 1)
                    if (rows.isNotEmpty()) repeat((number - lastRow - 1).coerceIn(0, 3)) { rows += emptyList<String>() }
                    lastRow = number
                    row = mutableListOf()
                    column = 0
                }
                "c" -> {
                    a.getValue("r")?.let { column = columnOf(it) }
                    type = a.getValue("t")
                    style = a.getValue("s")?.toIntOrNull() ?: 0
                    value.clear()
                }
                "v", "t" -> inValue = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) { if (inValue) value.append(ch, start, length) }

        override fun end(name: String) {
            when (name) {
                "v", "t" -> inValue = false
                "c" -> {
                    if (column >= MAX_COLUMNS) { if (value.isNotEmpty()) cut = true; return }
                    if (value.isNotEmpty()) {
                        while (row.size < column) row += ""
                        val shown = display(value.toString())
                        chars += shown.length
                        row += shown
                    }
                    column++
                }
                "row" -> {
                    if (row.isNotEmpty() || rows.isNotEmpty()) rows += row
                    if (rows.size >= MAX_ROWS || chars > MAX_CHARS) throw EnoughException()
                }
                "sheetData" -> while (rows.lastOrNull()?.isEmpty() == true) rows.removeAt(rows.lastIndex)
            }
        }

        private fun display(raw: String): String = when (type) {
            "s" -> raw.toIntOrNull()?.let(shared::getOrNull).orEmpty()
            "b" -> if (raw == "1") "TRUE" else "FALSE"
            null, "n" -> raw.toDoubleOrNull()?.takeIf { style in dates }?.let { formatDate(it, since1904) } ?: number(raw)
            else -> raw
        }
    }

    /** "AB12" is column 27. */
    internal fun columnOf(cell: String): Int =
        (cell.takeWhile { it in 'A'..'Z' }.take(4).fold(0) { n, c -> n * 26 + (c - 'A' + 1) } - 1).coerceAtLeast(0)

    // endregion
}
