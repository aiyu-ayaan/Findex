package com.aiyu.findex.ui.explorer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameValidationTest {

    @Test fun rejectsBlankSlashAndDotNames() {
        assertEquals(NameValidationError.BLANK, validateEntryName(""))
        assertEquals(NameValidationError.BLANK, validateEntryName("   "))
        assertEquals(NameValidationError.SLASH, validateEntryName("bad/name.txt"))
        assertEquals(NameValidationError.SLASH, validateEntryName("a\u0000b"))
        assertEquals(NameValidationError.RESERVED, validateEntryName("."))
        assertEquals(NameValidationError.RESERVED, validateEntryName(".."))
        assertEquals(NameValidationError.RESERVED, validateEntryName(" .. "))
    }

    @Test fun acceptsValidNamesIncludingDotfiles() {
        assertNull(validateEntryName("notes.txt"))
        assertNull(validateEntryName(".gitignore"))
        assertNull(validateEntryName("a..b.txt"))
        assertNull(validateEntryName("My Folder"))
    }
}
