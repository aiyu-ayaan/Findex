package com.aiyu.findex.core.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ContentSearchTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun snippetShowsTheTextAroundTheHit() {
        assertEquals("one two", ContentSearch.snippet("one\ntwo", "TWO"))
        assertEquals("one two", ContentSearch.snippet("one\n  two", "one two"))
        assertNull(ContentSearch.snippet("one two", "three"))
        val long = ContentSearch.snippet("x".repeat(500) + "needle" + "y".repeat(500), "needle")!!
        assertTrue(long.startsWith("…x") && long.endsWith("y…") && "needle" in long && long.length < 140)
    }

    @Test fun findsTextInLatin1AndUtf8() {
        val utf = folder.newFile("a.txt").apply { writeText("grüße aus Köln") }
        val latin = folder.newFile("b.txt").apply { writeBytes("grüße".toByteArray(Charsets.ISO_8859_1)) }
        assertEquals("grüße aus Köln", ContentSearch.text(utf, "KÖLN"))
        assertEquals("grüße", ContentSearch.text(latin, "grüße"))
    }

    @Test fun findsTextInWord() {
        val doc = folder.newFile("a.docx")
        ZipOutputStream(doc.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write("""<w:document xmlns:w="w"><w:body><w:p><w:r><w:t>The quarterly </w:t></w:r><w:r><w:t>report</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
        }
        assertEquals("The quarterly report", ContentSearch.office(doc, "quarterly report"))
        assertNull(ContentSearch.office(doc, "invoice"))
    }
}
