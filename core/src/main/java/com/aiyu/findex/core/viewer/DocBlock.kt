package com.aiyu.findex.core.viewer

/** What the document preview shows; every format is read into this. */
sealed interface DocBlock {
    /** [heading] is 0 for body text, 1 to 6 for headings. [marker] is the bullet or number of a list item. */
    data class Paragraph(
        val spans: List<DocSpan>,
        val heading: Int = 0,
        val marker: String? = null,
        val indent: Int = 0,
        val quote: Boolean = false,
        val code: Boolean = false
    ) : DocBlock {
        val text: String get() = spans.joinToString("") { it.text }
    }

    /** The first row is a header when [header] is set. */
    data class Table(val rows: List<List<String>>, val header: Boolean = false) : DocBlock

    /** A sheet name, or the number of a slide. */
    data class Section(val sheet: String? = null, val slide: Int = 0) : DocBlock

    data object Rule : DocBlock

    /** A picture inside the document; [id] is what [OfficeDocuments.imageBytes] takes. */
    data class Image(val id: String, val description: String? = null) : DocBlock
}

data class DocSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val link: String? = null)

/** [truncated]: the file goes on after what is shown. */
data class ParsedDocument(val blocks: List<DocBlock>, val truncated: Boolean = false)
