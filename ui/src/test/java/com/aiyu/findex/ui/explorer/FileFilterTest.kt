package com.aiyu.findex.ui.explorer

import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.core.model.StorageItem
import org.junit.Assert.assertEquals
import org.junit.Test

class FileFilterTest {
    private val day = 86_400_000L
    private val now = 1_000 * day
    private val mb = 1_000_000L
    private val items = listOf(
        StorageItem("/dir", "dir", isDirectory = true),
        StorageItem("/a.JPG", "a.JPG", size = 2 * mb, lastModified = now, extension = "JPG"),
        StorageItem("/b.pdf", "b.pdf", size = mb, lastModified = now - 10 * day, extension = "pdf"),
        StorageItem("/c.pdf", "c.pdf", size = mb - 1, lastModified = now - 40 * day, extension = "pdf")
    )

    private fun names(filter: FileFilter, keepFolders: Boolean = false) = items.filteredBy(filter, keepFolders, now).map { it.name }

    @Test fun fieldsCombine() {
        assertEquals(items.map { it.name }, names(FileFilter.NONE))
        assertEquals(listOf("a.JPG"), names(FileFilter(category = FileCategory.PHOTOS)))
        assertEquals(listOf("a.JPG", "b.pdf"), names(FileFilter(size = SizeRange.MEDIUM)))
        assertEquals(listOf("b.pdf"), names(FileFilter(withinDays = 30, extensions = setOf("pdf"))))
        assertEquals(listOf("dir", "a.JPG"), names(FileFilter(extensions = setOf("jpg")), keepFolders = true))
    }

    @Test fun filteringDropsHiddenFilesFromTheSelection() {
        val visible = items.filteredBy(FileFilter(category = FileCategory.PHOTOS), keepFolders = true, now = now)
        assertEquals(setOf("/a.JPG"), setOf("/a.JPG", "/b.pdf").keepVisible(visible))
    }

    @Test fun commonExtensionsKeepPickedOnes() {
        assertEquals(listOf("pdf", "zip"), items.commonExtensions(picked = setOf("zip"), max = 1))
    }

    @Test fun dateAddedFallsBackToModified() {
        val day = 86_400_000L
        val now = 100 * day
        val old = StorageItem("/a", "a", lastModified = 1, added = now - day / 2)
        val plain = StorageItem("/b", "b", lastModified = now - day / 2)
        val stale = StorageItem("/c", "c", lastModified = now, added = 1)
        assertEquals(listOf(old, plain), listOf(old, plain, stale).filteredBy(FileFilter(addedWithinDays = 1), keepFolders = false, now = now))
    }
}
