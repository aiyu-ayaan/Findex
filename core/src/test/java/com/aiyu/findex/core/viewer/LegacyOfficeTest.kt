package com.aiyu.findex.core.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException

/** The files in resources/office were saved by LibreOffice. */
class LegacyOfficeTest {
    private fun file(name: String): File {
        val bytes = java.util.zip.ZipInputStream(javaClass.getResourceAsStream("/office.zip")!!).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == name }
            zip.readBytes()
        }
        return temp(bytes, name.substringAfterLast('.'))
    }

    private fun temp(bytes: ByteArray, extension: String = "doc") =
        File.createTempFile("old", ".$extension").apply { deleteOnExit(); writeBytes(bytes) }

    private fun text(blocks: List<DocBlock>) = blocks.filterIsInstance<DocBlock.Paragraph>().map { it.text }

    private fun pictureSizes(file: File) =
        OfficeDocuments.parse(file).blocks.filterIsInstance<DocBlock.Image>().map { OfficeDocuments.imageBytes(file, it.id)?.size }

    private fun sales() = listOf(listOf("", "Sales"), listOf("Jan", "10"), listOf("Feb", "25"), listOf("Mar", "17"))

    @Test fun docHeadingsListsTablesAndPictures() {
        val blocks = OfficeDocuments.parse(file("doc.doc")).blocks.filter { it !is DocBlock.Image }
        val paragraphs = blocks.filterIsInstance<DocBlock.Paragraph>()
        assertEquals(1, paragraphs.first { it.text == "Project plan" }.heading)
        assertEquals("•" to 1, paragraphs.first { it.text == "Nested" }.let { it.marker to it.indent })
        assertEquals(listOf("Item", "Cost"), blocks.filterIsInstance<DocBlock.Table>().single().rows.first())
        assertEquals("Ünïcödé हिन्दी", paragraphs.last().text)

        val pictured = file("media.doc")
        assertEquals(listOf("Doc with a picture", "Text above.", "Text below."), text(OfficeDocuments.parse(pictured).blocks))
        assertEquals(listOf<Int?>(1988), pictureSizes(pictured))
    }

    @Test fun xlsSheetsDatesAndPictures() {
        val tables = OfficeDocuments.parse(file("book.xls")).blocks.filterIsInstance<DocBlock.Table>()
        assertEquals(listOf("1", "2026-01-02", "Row 1"), tables[0].rows.first())
        assertEquals(listOf("second sheet"), tables[1].rows.single())
        val media = file("media.xls")
        assertEquals(listOf<Int?>(1988), pictureSizes(media))
        assertEquals(sales(), OfficeDocuments.parse(media).blocks.filterIsInstance<DocBlock.Table>().last().rows)
    }

    @Test fun pptSlidesAndPictures() {
        val deck = OfficeDocuments.parse(file("deck.ppt")).blocks
        assertEquals(listOf("Title 1", "Point on slide 1", "Title 2", "Point on slide 2"), text(deck).take(4))
        // The chart shows its numbers, not its preview drawing.
        val media = file("media.ppt")
        assertEquals(listOf<Int?>(1988), pictureSizes(media))
        assertEquals(sales(), OfficeDocuments.parse(media).blocks.filterIsInstance<DocBlock.Table>().single().rows)
    }

    @Test fun aWrongPieceCountIsAnError() {
        val bytes = file("doc.doc").readBytes()
        // The piece table: tag 2, its length, then a first position of 0.
        val at = (1024 until bytes.size - 9).first { bytes[it] == 2.toByte() && (bytes.i32(it + 1) - 4) % 12 == 0 && bytes.i32(it + 1) in 16..2000 && bytes.i32(it + 5) == 0 }
        bytes[at + 4] = 0x70
        assertThrows(IOException::class.java) { OfficeDocuments.parse(temp(bytes)) }
    }

    @Test fun brokenFilesFailCleanly() {
        val whole = file("doc.doc").readBytes()
        assertThrows(IOException::class.java) { OfficeDocuments.parse(temp(whole.copyOf(700))) }
        assertThrows(IOException::class.java) { OfficeDocuments.parse(temp("{\\rtf1 hello}".toByteArray())) }
        // Whatever bytes are damaged, the answer is a document or an IOException.
        val random = java.util.Random(1)
        for (name in listOf("media.doc", "media.xls", "media.ppt")) {
            val bytes = file(name).readBytes()
            val extension = name.substringAfterLast('.')
            repeat(300) {
                val bad = bytes.copyOf()
                repeat(8) { bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
                try { OfficeDocuments.parse(temp(bad, extension)) } catch (_: IOException) {}
            }
        }
    }
}
