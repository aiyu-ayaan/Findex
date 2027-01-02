package com.aiyu.findex.core.viewer

import com.aiyu.findex.core.viewer.DocBlock.Paragraph
import com.aiyu.findex.core.viewer.DocBlock.Section
import com.aiyu.findex.core.viewer.DocBlock.Table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentFormatsTest {
    private fun office(extension: String, vararg parts: Pair<String, String>): File =
        File.createTempFile("doc", ".$extension").apply {
            deleteOnExit()
            ZipOutputStream(outputStream()).use { zip -> parts.forEach { (name, xml) -> zip.putNextEntry(ZipEntry(name)); zip.write(xml.toByteArray()); zip.closeEntry() } }
        }

    private fun word(body: String, prolog: String = "") =
        office("docx", "word/document.xml" to """$prolog<w:document xmlns:w="w" xmlns:mc="mc"><w:body>$body</w:body></w:document>""")

    @Test fun docxTextStylesAndTables() {
        val blocks = OfficeDocuments.parse(word(
            """<w:p><w:pPr><w:pStyle w:val="Heading2"/><w:numPr><w:ilvl w:val="1"/><w:numId w:val="3"/></w:numPr></w:pPr><w:r><w:t>Plan</w:t></w:r></w:p>
               <w:p><w:r><w:t xml:space="preserve">a </w:t></w:r><w:r><w:rPr><w:b/></w:rPr><w:t>b</w:t></w:r><w:r><w:rPr><w:b w:val="0"/></w:rPr><w:t>c</w:t></w:r></w:p>
               <w:p><w:pPr><w:numPr><w:ilvl w:val="1"/></w:numPr></w:pPr><w:r><w:t>item</w:t></w:r></w:p>
               <w:tbl><w:tr><w:tc><w:p><w:r><w:t>x</w:t></w:r></w:p><w:p><w:r><w:t>y</w:t></w:r></w:p></w:tc><w:tc><w:p/></w:tc></w:tr></w:tbl>
               <mc:AlternateContent><mc:Fallback><w:p><w:r><w:t>twice</w:t></w:r></w:p></mc:Fallback></mc:AlternateContent>"""
        )).blocks
        assertEquals(
            listOf(
                Paragraph(listOf(DocSpan("Plan")), heading = 2),
                Paragraph(listOf(DocSpan("a "), DocSpan("b", bold = true), DocSpan("c"))),
                Paragraph(listOf(DocSpan("item")), marker = "•", indent = 1),
                Table(listOf(listOf("x\ny", "")))
            ), blocks
        )
    }

    @Test fun externalEntitiesAreNotRead() {
        val secret = File.createTempFile("secret", ".txt").apply { deleteOnExit(); writeText("SECRET") }
        val file = word("<w:p><w:r><w:t>ok&x;</w:t></w:r></w:p>", """<!DOCTYPE d [<!ENTITY x SYSTEM "${secret.toURI()}">]>""")
        val shown = runCatching { OfficeDocuments.parse(file).blocks.toString() }.getOrDefault("")
        assertFalse("SECRET" in shown)
    }

    @Test fun xlsxValuesDatesAndGaps() {
        val doc = OfficeDocuments.parse(office("xlsx",
            "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Costs" sheetId="1" r:id="rId9"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId9" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>Name</t></si><si><r><t>Ri</t></r><r><t>ch</t></r><rPh><t>no</t></rPh></si></sst>""",
            "xl/styles.xml" to """<styleSheet><numFmts><numFmt numFmtId="170" formatCode="dd/mm/yyyy"/></numFmts><cellStyleXfs><xf numFmtId="14"/></cellStyleXfs><cellXfs><xf numFmtId="0"/><xf numFmtId="170"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
                <row r="3"><c r="A3"><v>0.30000000000000004</v></c><c r="B3" s="1"><v>45291</v></c><c r="C3" t="b"><v>1</v></c><c r="D3" t="inlineStr"><is><t>in</t></is></c></row>
                </sheetData></worksheet>"""
        ))
        assertEquals(listOf(Section(sheet = "Costs"), Table(listOf(listOf("Name", "", "Rich"), emptyList(), listOf("0.3", "2023-12-31", "TRUE", "in")))), doc.blocks)
        assertFalse(doc.truncated)
    }

    @Test fun xlsxWithManyFullSheetsIsCut() {
        val sheet = "<worksheet><sheetData>" + "<row>${"<c><v>7</v></c>".repeat(100)}</row>".repeat(5000) + "</sheetData></worksheet>"
        val doc = OfficeDocuments.parse(office("xlsx",
            "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets>${(1..4).joinToString("") { """<sheet name="S$it" r:id="r$it"/>""" }}</sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to "<Relationships>${(1..4).joinToString("") { """<Relationship Id="r$it" Target="worksheets/sheet$it.xml"/>""" }}</Relationships>",
            *(1..4).map { "xl/worksheets/sheet$it.xml" to sheet }.toTypedArray()
        ))
        assertTrue(doc.truncated)
        assertEquals(OfficeDocuments.MAX_CELLS, doc.blocks.filterIsInstance<DocBlock.Table>().sumOf { t -> t.rows.sumOf { it.size } })
    }

    @Test fun xlsxGapsFollowRowNumbers() {
        val rows = listOf(2, 3, 100, 101).joinToString("") { """<row r="$it"><c r="A$it"><v>$it</v></c></row>""" }
        val table = OfficeDocuments.parse(office("xlsx",
            "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="S" r:id="a"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="a" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to "<worksheet><sheetData>$rows</sheetData></worksheet>"
        )).blocks[1] as Table
        assertEquals(listOf("2", "3", "", "", "", "100", "101"), table.rows.map { it.firstOrNull().orEmpty() })
    }

    @Test fun docxKeepsTextAroundTextBoxes() {
        val blocks = OfficeDocuments.parse(word(
            """<w:p><w:r><w:t>before</w:t></w:r><w:r><w:txbxContent><w:p><w:r><w:t>boxed</w:t></w:r></w:p></w:txbxContent></w:r><w:r><w:t>after</w:t></w:r></w:p>"""
        )).blocks
        assertEquals(listOf("before", "boxed", "after"), blocks.map { (it as Paragraph).text })
    }

    @Test fun excelNumbersAndDates() {
        assertEquals("1900-01-01", OfficeDocuments.formatDate(1.0, false))
        assertEquals("1900-03-01", OfficeDocuments.formatDate(61.0, false))
        assertEquals("2023-12-31 12:00", OfficeDocuments.formatDate(45291.5, false))
        assertEquals("06:00", OfficeDocuments.formatDate(0.25, false))
        assertTrue(OfficeDocuments.isDateFormat("yyyy-mm-dd"))
        assertFalse(OfficeDocuments.isDateFormat("""#,##0.00 "days";[Red]-0"""))
        assertEquals("1200", OfficeDocuments.number("1.2E3"))
        assertEquals(27, OfficeDocuments.columnOf("AB12"))
    }

    @Test fun pptxSlidesInPresentationOrder() {
        fun slide(text: String) = """<p:sld xmlns:p="p" xmlns:a="a"><p:sp><p:nvPr><p:ph type="title"/></p:nvPr><a:p><a:r><a:rPr b="1"/><a:t>$text</a:t></a:r></a:p></p:sp><p:sp><a:p><a:r><a:t>body</a:t></a:r></a:p></p:sp></p:sld>"""
        val blocks = OfficeDocuments.parse(office("pptx",
            "ppt/presentation.xml" to """<p:presentation xmlns:p="p" xmlns:r="r"><p:sldIdLst><p:sldId id="256" r:id="b"/><p:sldId id="257" r:id="a"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships><Relationship Id="a" Target="slides/slide1.xml"/><Relationship Id="b" Target="slides/slide2.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to slide("one"), "ppt/slides/slide2.xml" to slide("two")
        )).blocks
        assertEquals(listOf(Section(slide = 1), Paragraph(listOf(DocSpan("two", bold = true)), heading = 2), Paragraph(listOf(DocSpan("body")))), blocks.take(3))
        assertEquals("one", (blocks[4] as Paragraph).text)
    }

    @Test fun brokenFilesFailCleanly() {
        val notZip = File.createTempFile("not", ".docx").apply { deleteOnExit(); writeText("nope") }
        assertThrows(IOException::class.java) { OfficeDocuments.parse(notZip) }
        assertThrows(IOException::class.java) { OfficeDocuments.parse(office("docx", "other.xml" to "<a/>")) }
        assertThrows(IOException::class.java) { OfficeDocuments.parse(office("docx", "word/document.xml" to "<a><b>")) }
    }

    @Test fun picturesAndChartsFollowTheText() {
        val doc = OfficeDocuments.parse(office("docx",
            "word/document.xml" to """<w:document xmlns:w="w" xmlns:a="a" xmlns:r="r" xmlns:c="c" xmlns:wp="wp"><w:body>
                <w:p><w:r><w:t>before</w:t></w:r><w:r><wp:docPr descr="cat"/><a:blip r:embed="p"/></w:r><w:r><a:blip r:embed="web"/></w:r></w:p>
                <w:p><w:r><c:chart r:id="g"/></w:r></w:p></w:body></w:document>""",
            "word/_rels/document.xml.rels" to """<Relationships><Relationship Id="p" Target="../word/media/a.png"/>
                <Relationship Id="web" TargetMode="External" Target="http://example.org/x.png"/><Relationship Id="g" Target="charts/c.xml"/></Relationships>""",
            "word/media/a.png" to "PNG",
            "word/charts/c.xml" to """<c:chartSpace xmlns:c="c"><c:ser><c:tx><c:v>Cost</c:v></c:tx>
                <c:cat><c:strCache><c:pt idx="0"><c:v>Jan</c:v></c:pt><c:pt idx="1"><c:v>Feb</c:v></c:pt></c:strCache></c:cat>
                <c:val><c:numCache><c:formatCode>General</c:formatCode><c:pt idx="1"><c:v>2.0</c:v></c:pt></c:numCache></c:val></c:ser></c:chartSpace>"""
        ))
        assertEquals(
            listOf(
                Paragraph(listOf(DocSpan("before"))),
                DocBlock.Image("word/media/a.png", "cat"),
                Table(listOf(listOf("", "Cost"), listOf("Jan", ""), listOf("Feb", "2")), header = true)
            ), doc.blocks
        )
    }

    @Test fun csvQuotesAndSeparators() {
        val rows = (PlainFormats.csv("a;b\r\n\"x;\"\"1\"\"\ny\";2\n\n3;").blocks.single() as Table).rows
        assertEquals(listOf(listOf("a", "b"), listOf("x;\"1\"\ny", "2"), listOf("3", "")), rows)
        assertTrue(PlainFormats.csv("").blocks.isEmpty())
    }

    @Test fun markdownBlocks() {
        val blocks = PlainFormats.markdown("# T #\none\ntwo **b _i_** `c`\n\n- [x] done\n  1. n\n> q\n\n```kt\n# no\n```\n---\n|a|b|\n|-|-|\n|1|**2**|\n[s](https://e.org) snake_case_name")
        assertEquals(Paragraph(listOf(DocSpan("T")), heading = 1), blocks[0])
        assertEquals(
            listOf(DocSpan("one two "), DocSpan("b ", bold = true), DocSpan("i", bold = true, italic = true), DocSpan(" "), DocSpan("c", code = true)),
            (blocks[1] as Paragraph).spans
        )
        assertEquals(Paragraph(listOf(DocSpan("done")), marker = "☑"), blocks[2])
        assertEquals(Paragraph(listOf(DocSpan("n")), marker = "1.", indent = 1), blocks[3])
        assertTrue((blocks[4] as Paragraph).quote)
        assertEquals("# no", (blocks[5] as Paragraph).text)
        assertEquals(DocBlock.Rule, blocks[6])
        assertEquals(Table(listOf(listOf("a", "b"), listOf("1", "2")), header = true), blocks[7])
        assertEquals(listOf(DocSpan("s", link = "https://e.org"), DocSpan(" snake_case_name")), (blocks[8] as Paragraph).spans)
    }

    @Test fun docxManyRunsMergeInLinearTime() {
        val runs = buildString {
            repeat(15_000) { append("<w:r><w:t>a</w:t></w:r>") }
            append("<w:r><w:rPr><w:b/></w:rPr><w:t>B</w:t></w:r>")
            append("<w:r><w:rPr><w:b/></w:rPr><w:t>2</w:t></w:r>")
        }
        val blocks = OfficeDocuments.parse(word("<w:p>$runs</w:p>")).blocks
        assertEquals(1, blocks.size)
        val paragraph = blocks.single() as Paragraph
        assertEquals(2, paragraph.spans.size)
        assertEquals(15_000, paragraph.spans[0].text.length)
        assertFalse(paragraph.spans[0].bold)
        assertEquals(DocSpan("B2", bold = true), paragraph.spans[1])
    }
}
