package com.aiyu.findex.ui.explorer

import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.ui.components.categoryOf

private const val MB = 1_000_000L // decimal, like formatSize
private const val DAY_MS = 86_400_000L

/** Lower bound included, upper bound not. */
enum class SizeRange(val min: Long, val max: Long) {
    SMALL(0, MB), MEDIUM(MB, 100 * MB), LARGE(100 * MB, 1000 * MB), HUGE(1000 * MB, Long.MAX_VALUE)
}

val FILTER_DAYS = listOf(1, 7, 30, 365)

/**
 * Narrows a file list; every set field has to match.
 * No "date created": Android's shared storage reports the modified date for it.
 */
data class FileFilter(
    val category: FileCategory? = null,
    val size: SizeRange? = null,
    /** Changed at most this many days ago. */
    val withinDays: Int? = null,
    val addedWithinDays: Int? = null,
    val extensions: Set<String> = emptySet()
) {
    val isActive: Boolean get() = this != NONE

    fun matches(item: StorageItem, now: Long = System.currentTimeMillis()): Boolean =
        !item.isDirectory &&
            (category == null || categoryOf(item.extension) == category) &&
            (size == null || (item.size >= size.min && item.size < size.max)) &&
            (withinDays == null || item.lastModified >= now - withinDays * DAY_MS) &&
            (addedWithinDays == null || item.addedOrModified >= now - addedWithinDays * DAY_MS) &&
            (extensions.isEmpty() || item.extension.lowercase() in extensions)

    companion object { val NONE = FileFilter() }
}

/** [keepFolders] while browsing, so the user can still walk down; a search result list drops them. */
fun List<StorageItem>.filteredBy(filter: FileFilter, keepFolders: Boolean, now: Long = System.currentTimeMillis()): List<StorageItem> =
    if (!filter.isActive) this else filter { (keepFolders && it.isDirectory) || filter.matches(it, now) }

/** What can be picked under "Extension": the most common ones here, plus those already picked. */
fun List<StorageItem>.commonExtensions(picked: Set<String>, max: Int = 12): List<String> {
    val counts = filter { !it.isDirectory && it.extension.isNotEmpty() }.groupingBy { it.extension.lowercase() }.eachCount()
    return (counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(max).map { it.key } + picked).distinct()
}

/** Hidden files must not stay selected: Delete works on the selection, not on what is visible. */
fun Set<String>.keepVisible(items: List<StorageItem>): Set<String> {
    if (isEmpty()) return this
    val paths = items.mapTo(HashSet()) { it.path }
    return filterTo(HashSet()) { it in paths }
}
