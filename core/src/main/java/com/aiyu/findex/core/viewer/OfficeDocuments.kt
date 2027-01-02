package com.aiyu.findex.core.viewer

import com.aiyu.findex.core.util.readUpTo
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
 * shortcut: pictures in reading order and charts as tables, but no page layout or formulas; use a rendering engine when the preview must look like the original.
 */
object OfficeDocuments {
    val EXTENSIONS = setOf("docx", "xlsx", "pptx", "doc", "xls", "ppt")

    private const val MAX_BLOCKS = 20_000
    private const val MAX_ROWS = 5_000
    private const val MAX_COLUMNS = 100
    /** In all sheets of a workbook together: about 60 MB of memory. */
    internal const val MAX_CELLS = 1_000_000
    private const val MAX_CHARS = 8_000_000L
    /** One part of a document, unpacked. A small zip can unpack to gigabytes. */
    private const val MAX_PART_BYTES = 128L * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 24 * 1024 * 1024
    private const val MAX_POINTS = 2_000

    /** The bytes behind a [DocBlock.Image]; null when missing or too large to show. */
    fun imageBytes(file: File, id: String): ByteArray? = runCatching {
        if (LegacyOffice.isImage(id)) LegacyOffice.imageBytes(file, id, MAX_IMAGE_BYTES)
        else ZipFile(file).use { zip ->
            zip.getEntry(id)?.let { entry ->
                zip.getInputStream(entry).use { it.readUpTo(MAX_IMAGE_BYTES + 1) }.takeIf { it.size <= MAX_IMAGE_BYTES }
            }
        }
    }.getOrNull()

    /** Ends the parsing early, keeping what was read. */
    private class EnoughException : SAXException("enough")

    @Throws(IOException::class)
    fun parse(file: File, extension: String = file.extension): ParsedDocument = try {
        if (isCompound(file)) LegacyOffice.parse(file) else ZipFile(file).use { zip ->
            // A name says little: an old extension is often on a new file.
            val kind = when {
                zip.getEntry("word/document.xml") != null -> "docx"
                zip.getEntry("xl/workbook.xml") != null -> "xlsx"
                zip.getEntry("ppt/presentation.xml") != null -> "pptx"
                else -> extension.lowercase()
            }
            when (kind) {
                "docx" -> text(zip, listOf("word/document.xml"), slides = false)
                "pptx" -> text(zip, parts(zip, "ppt/presentation.xml", "sldId").map { it.second }, slides = true)
                "xlsx" -> workbook(zip)
                else -> throw IOException("unsupported: $extension")
            }
        }
    } catch (e: SAXException) {
        throw IOException(e)
    } catch (e: IllegalArgumentException) {
        throw IOException("malformed document", e)
    }

    /** The data LibreOffice keeps with a chart it saves into an old file: an OpenDocument package. */
    internal fun openDocumentTables(bytes: ByteArray): List<DocBlock> {
        val content = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == "content.xml" } ?: return emptyList()
            zip.readUpTo(MAX_IMAGE_BYTES)
        }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var inText = false
        val handler = object : Handler() {
            override fun start(name: String, a: Attributes) {
                when (name) { "table-row" -> row = mutableListOf(); "table-cell" -> cell.clear(); "p" -> inText = true }
            }
            override fun characters(ch: CharArray, start: Int, length: Int) { if (inText && cell.length < 1_000) cell.append(ch, start, length) }
            override fun end(name: String) {
                when (name) {
                    "p" -> inText = false
                    "table-cell" -> if (row.size < MAX_COLUMNS) row.add(cell.toString().also { cell.clear() })
                    "table-row" -> if (rows.size < MAX_ROWS) rows.add(row)
                }
            }
        }
        secureSaxFactory().newSAXParser().parse(content.inputStream(), handler)
        return if (rows.isEmpty()) emptyList() else listOf(DocBlock.Table(rows, header = true))
    }

    private fun isCompound(file: File) =
        file.inputStream().use { it.readUpTo(CompoundFile.MAGIC.size) }.contentEquals(CompoundFile.MAGIC)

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
        val targets = rels(zip, index, required = true)
        val found = mutableListOf<Pair<String, String>>()
        zip.read(index, object : Handler() {
            override fun start(name: String, a: Attributes) {
                if (name != element) return
                // <p:sldId id="256" r:id="rId2">: the prefixed one is the reference.
                val ref = (0 until a.length).firstOrNull { a.getQName(it).endsWith(":id") }?.let(a::getValue)
                targets[ref]?.let { found += a.getValue("name").orEmpty() to it.path }
            }
        }, required = true)
        return found
    }

    private class Rel(val type: String, val path: String)

    /** What [part] links to inside the zip, by id. Links to the outside are left out: nothing is ever fetched. */
    private fun rels(zip: ZipFile, part: String, required: Boolean = false): Map<String, Rel> {
        val folder = part.substringBeforeLast('/', "")
        val targets = HashMap<String, Rel>()
        zip.read("$folder/_rels/${part.substringAfterLast('/')}.rels", object : Handler() {
            override fun start(name: String, a: Attributes) {
                if (name != "Relationship" || a.getValue("TargetMode") == "External") return
                val target = a.getValue("Target") ?: return
                val full = if (target.startsWith("/")) target else "$folder/$target"
                val steps = ArrayList<String>()
                for (step in full.split('/')) when (step) {
                    "", "." -> Unit
                    ".." -> steps.removeLastOrNull()
                    else -> steps.add(step)
                }
                targets[a.getValue("Id") ?: return] = Rel(a.getValue("Type").orEmpty(), steps.joinToString("/"))
            }
        }, required = required)
        return targets
    }

    // endregion

    // region Charts: shown as a table of the numbers the file keeps for them

    private fun chart(zip: ZipFile, path: String): List<DocBlock> {
        val handler = ChartHandler().also { zip.read(path, it) }
        return chartBlocks(handler.title.toString(), handler.series)
    }

    /** A chart of any format: its title, then one row for each point. */
    internal fun chartBlocks(title: String, all: List<Series>): List<DocBlock> {
        val series = all.filter { it.values.isNotEmpty() }
        if (series.isEmpty()) return emptyList()
        val points = series.flatMapTo(sortedSetOf()) { it.values.keys + it.categories.keys }
        val header = listOf("") + series.map { it.name }
        val rows = points.map { i -> listOf(series.firstNotNullOfOrNull { it.categories[i] } ?: "${i + 1}") + series.map { it.values[i].orEmpty() } }
        return listOfNotNull(title.trim().takeIf { it.isNotEmpty() }?.let { DocBlock.Paragraph(listOf(DocSpan(it, bold = true))) }) +
            DocBlock.Table(listOf(header) + rows, header = true)
    }

    internal class Series {
        var name = ""
        val categories = HashMap<Int, String>()
        val values = HashMap<Int, String>()
    }

    private class ChartHandler : Handler() {
        val series = mutableListOf<Series>()
        val title = StringBuilder()
        private var current: Series? = null
        private var axis: String? = null
        private var point = 0
        private var inTitle = false
        private var capture = false
        private var inFormat = false
        private var dates = false
        private val text = StringBuilder()

        override fun start(name: String, a: Attributes) {
            when (name) {
                "ser" -> current = Series().also(series::add)
                "title" -> inTitle = series.isEmpty() && title.isEmpty()
                "tx", "cat", "val", "xVal", "yVal" -> { axis = name; dates = false; point = 0 }
                "pt" -> point = a.getValue("idx")?.toIntOrNull() ?: 0
                "v" -> { capture = true; text.clear() }
                "formatCode" -> { inFormat = true; text.clear() }
                "t" -> if (inTitle) { capture = true; text.clear() }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) { if ((capture || inFormat) && text.length < 1_000) text.append(ch, start, length) }

        override fun end(name: String) {
            when (name) {
                "formatCode" -> { inFormat = false; dates = isDateFormat(text.toString()) }
                "t" -> if (inTitle && capture) { capture = false; title.append(text) }
                "title" -> inTitle = false
                "v" -> {
                    capture = false
                    val s = current ?: return
                    if (point !in 0 until MAX_POINTS) return
                    val raw = text.toString()
                    val shown = if (dates) raw.toDoubleOrNull()?.let { formatDate(it, false) } ?: raw else number(raw)
                    when (axis) {
                        "tx" -> s.name = raw
                        "cat", "xVal" -> s.categories[point] = shown
                        "val", "yVal" -> s.values[point] = shown
                    }
                }
                "ser" -> current = null
            }
        }
    }

    // endregion

    // region DOCX and PPTX: both are paragraphs "p" of runs "r" with text "t", and tables "tbl", "tr", "tc"

    private fun text(zip: ZipFile, paths: List<String>, slides: Boolean): ParsedDocument {
        val blocks = mutableListOf<DocBlock>()
        paths.forEachIndexed { index, path ->
            if (slides) blocks += DocBlock.Section(slide = index + 1)
            val handler = TextHandler(blocks, zip, rels(zip, path))
            if (!zip.read(path, handler, required = !slides)) return ParsedDocument(blocks, truncated = true)
        }
        return ParsedDocument(blocks)
    }

    private val HEADING_STYLE = Regex("""(?i)^heading\s?([1-6])$""")

    private class TextHandler(
        private val blocks: MutableList<DocBlock>,
        private val zip: ZipFile,
        private val links: Map<String, Rel>
    ) : Handler() {
        private var description: String? = null
        private var bullet = false
        /** Pictures of a table cell; a cell holds only text, so they follow the table. */
        private val afterTable = mutableListOf<DocBlock>()

        private fun place(found: List<DocBlock>) {
            if (tables > 0) { afterTable += found; return }
            // The text before the picture comes before it.
            if (hasSpans()) endParagraph()
            blocks += found
        }

        private fun picture(id: String?) {
            val part = links[id]?.path ?: return
            place(listOf(DocBlock.Image(part, description)))
            description = null
        }

        private var spans = mutableListOf<DocSpan>()
        private val pendingSpan = StringBuilder()
        private var pendingBold = false
        private var pendingItalic = false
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
                "docPr", "cNvPr" -> description = a.getValue("descr")?.takeIf { it.isNotBlank() }
                "buBlip" -> bullet = true
                "blip" -> if (!bullet) picture(a.named("embed"))
                "imagedata" -> picture(a.named("id"))
                "chart" -> links[a.named("id")]?.let { place(chart(zip, it.path)) }
                "ph" -> slideTitle = a.getValue("type") in setOf("title", "ctrTitle")
                // A text box sits inside a paragraph: keep what that one already said.
                "p" -> { if (hasSpans()) endParagraph(); heading = if (slideTitle) 2 else 0; listLevel = -1 }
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

        private fun hasSpans(): Boolean = spans.isNotEmpty() || pendingSpan.isNotEmpty()

        private fun flushPendingSpan() {
            if (pendingSpan.isNotEmpty()) {
                spans += DocSpan(pendingSpan.toString(), pendingBold, pendingItalic)
                pendingSpan.clear()
            }
        }

        private fun addSpan(value: String) {
            if (value.isEmpty()) return
            chars += value.length
            if (pendingSpan.isNotEmpty() && (pendingBold != bold || pendingItalic != italic)) {
                flushPendingSpan()
            }
            if (pendingSpan.isEmpty()) {
                pendingBold = bold
                pendingItalic = italic
            }
            pendingSpan.append(value)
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
                "buBlip" -> bullet = false
            }
            if (blocks.size >= MAX_BLOCKS || chars > MAX_CHARS) throw EnoughException()
        }

        private fun endTable() {
            if (rows.any { r -> r.any { it.isNotEmpty() } }) blocks += DocBlock.Table(rows)
            blocks += afterTable
            afterTable.clear()
        }

        private fun endParagraph() {
            flushPendingSpan()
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
        var cells = 0
        for ((name, path) in sheets) {
            if (cells >= MAX_CELLS) { truncated = true; break }
            blocks += DocBlock.Section(sheet = name)
            val sheet = SheetHandler(shared, dates, since1904, MAX_CELLS - cells)
            if (!zip.read(path, sheet) || sheet.cut) truncated = true
            cells += sheet.cells
            if (sheet.rows.isNotEmpty()) blocks += DocBlock.Table(sheet.rows)
            // Pictures, charts and text boxes float above the cells; they follow the table.
            rels(zip, path).values.filter { it.type.endsWith("/drawing") }.forEach { drawing ->
                if (!zip.read(drawing.path, TextHandler(blocks, zip, rels(zip, drawing.path)))) truncated = true
            }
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
        if (days == 0L && !since1904) return LocalDate.ofEpochDay(0).atStartOfDay().plusSeconds(seconds).toLocalTime().toString()
        // Excel counts a 29 February 1900 that never was; from March 1900 on, this start day makes up for it.
        val start = if (since1904) LocalDate.of(1904, 1, 1) else if (days < 60) LocalDate.of(1899, 12, 31) else LocalDate.of(1899, 12, 30)
        val time: LocalDateTime = start.plusDays(days).atStartOfDay().plusSeconds(seconds)
        return if (seconds == 0L) time.toLocalDate().toString() else time.toString().replace('T', ' ')
    }

    /** 0.1 + 0.2 is stored as 0.30000000000000004: show at most 15 digits, as spreadsheets do. */
    internal fun number(raw: String): String = raw.toBigDecimalOrNull()
        ?.takeIf { it.scale() in -20..400 }
        ?.round(java.math.MathContext(15))?.stripTrailingZeros()?.let { if (it.scale() in -20..20) it.toPlainString() else it.toString() } ?: raw

    private class SheetHandler(private val shared: List<String>, private val dates: Set<Int>, private val since1904: Boolean, private val maxCells: Int) : Handler() {
        var cells = 0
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
                    cells += row.size
                    if (cells >= maxCells || rows.size >= MAX_ROWS || chars > MAX_CHARS) throw EnoughException()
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
