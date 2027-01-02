package com.aiyu.findex.core.search

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import android.provider.MediaStore
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.repository.isInFindexStore
import com.aiyu.findex.core.repository.toStorageItem
import com.aiyu.findex.core.util.readUpTo
import com.aiyu.findex.core.viewer.DocBlock
import com.aiyu.findex.core.viewer.OfficeDocuments
import com.aiyu.findex.core.viewer.TextDocuments
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import java.io.File
import javax.inject.Inject

/** A file with the searched text in it; [snippet] is the text around the first hit. */
data class ContentMatch(val item: StorageItem, val snippet: String)

/**
 * Searches inside text, Office and PDF files, newest first.
 * shortcut: reads every file for every search; build a text index in Room if that gets too slow on large libraries.
 */
class ContentSearch @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** Emits each match as soon as it is found. */
    fun search(query: String): Flow<ContentMatch> = flow {
        val term = query.trim()
        if (term.isEmpty()) return@flow
        val (office, other) = candidates().partition { it.substringAfterLast('.').lowercase() in OfficeDocuments.EXTENSIONS }
        // One Office file at a time, they take much memory and time; next to the others, so their hits don't wait.
        emitAll(merge(matches(other, term, parallel = 2), matches(office, term, parallel = 1)))
    }.flowOn(Dispatchers.IO)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun matches(paths: List<String>, term: String, parallel: Int): Flow<ContentMatch> = paths.asFlow().flatMapMerge(parallel) { path ->
        flow { match(File(path), term)?.let { emit(ContentMatch(File(path).toStorageItem(), it)) } }.flowOn(Dispatchers.IO)
    }

    private fun candidates(): List<String> = buildList {
        val extensions = TEXT_EXTENSIONS + OfficeDocuments.EXTENSIONS + if (canReadPdf) setOf("pdf") else emptySet()
        context.contentResolver.query(
            MediaStore.Files.getContentUri("external"),
            arrayOf(MediaStore.MediaColumns.DATA),
            extensions.joinToString(" OR ") { "${MediaStore.MediaColumns.DATA} LIKE ?" },
            extensions.map { "%.$it" }.toTypedArray(),
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.takeUnless(::isInFindexStore)?.let(::add) }
    }

    private suspend fun match(file: File, term: String): String? {
        currentCoroutineContext().ensureActive()
        // A broken, locked or vanished file is no match; it must not end the search.
        return try {
            if (!file.isFile) null else when (file.extension.lowercase()) {
                "pdf" -> pdf(file, term)
                in OfficeDocuments.EXTENSIONS -> office(file, term)
                else -> text(file, term)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private suspend fun pdf(file: File, term: String): String? = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        if (Build.VERSION.SDK_INT >= 35) PdfRenderer(fd).use { pdf ->
            for (i in 0 until pdf.pageCount) {
                currentCoroutineContext().ensureActive()
                val text = pdf.openPage(i).use { page -> page.textContents.joinToString(" ") { it.text } }
                snippet(text, term)?.let { return@use it }
            }
            null
        } else if (Build.VERSION.SDK_INT >= 30 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13) PdfRendererPreV(fd).use { pdf ->
            for (i in 0 until pdf.pageCount) {
                currentCoroutineContext().ensureActive()
                val text = pdf.openPage(i).use { page -> page.textContents.joinToString(" ") { it.text } }
                snippet(text, term)?.let { return@use it }
            }
            null
        } else null
    }

    companion object {
        /** Reading text out of a PDF needs Android 15, or an older version with current Play system updates. */
        val canReadPdf: Boolean
            get() = Build.VERSION.SDK_INT >= 35 ||
                (Build.VERSION.SDK_INT >= 30 && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13)

        private const val MAX_TEXT_BYTES = 8 * 1024 * 1024
        private const val MAX_OFFICE_BYTES = 32L * 1024 * 1024
        private const val BEFORE = 30
        private const val AFTER = 90

        private val TEXT_EXTENSIONS = setOf(
            "txt", "md", "csv", "tsv", "log", "json", "xml", "html", "htm", "yaml", "yml", "ini", "conf", "properties",
            "srt", "vtt", "tex", "kt", "java", "py", "js", "css", "c", "cpp", "h", "sh", "sql"
        )

        internal fun text(file: File, term: String): String? {
            val bytes = file.inputStream().use { it.readUpTo(MAX_TEXT_BYTES) }
            return snippet(String(bytes, TextDocuments.detectCharset(bytes, cut = bytes.size == MAX_TEXT_BYTES)), term)
        }

        internal fun office(file: File, term: String): String? {
            if (file.length() > MAX_OFFICE_BYTES) return null
            return OfficeDocuments.parse(file).blocks.firstNotNullOfOrNull { block ->
                when (block) {
                    is DocBlock.Paragraph -> snippet(block.text, term)
                    is DocBlock.Table -> block.rows.firstNotNullOfOrNull { row -> snippet(row.joinToString(" "), term) }
                    is DocBlock.Section -> block.sheet?.let { snippet(it, term) }
                    else -> null
                }
            }
        }

        /** The text around the first [term] in [text] on one line; a line break in the text counts as a space. */
        internal fun snippet(text: String, term: String): String? {
            var at = text.indexOf(term, ignoreCase = true)
            var source = text
            if (at < 0 && term.any { it == ' ' }) {
                source = text.replace(Regex("\\s+"), " ")
                at = source.indexOf(term.replace(Regex("\\s+"), " "), ignoreCase = true)
            }
            if (at < 0) return null
            val from = (at - BEFORE).coerceAtLeast(0)
            val to = (at + term.length + AFTER).coerceAtMost(source.length)
            val part = source.substring(from, to).replace(Regex("\\s+"), " ").trim()
            return (if (from > 0) "…" else "") + part + if (to < source.length) "…" else ""
        }
    }
}
