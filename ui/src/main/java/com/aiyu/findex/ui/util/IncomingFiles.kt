package com.aiyu.findex.ui.util

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.system.Os
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Files other apps hand to Findex through "Open with" (ACTION_VIEW). The built-in viewers and the archive
 * browser work on paths, so a URI becomes a real path when it points into shared storage, or a cache copy.
 */
object IncomingFiles {
    private const val DIR = "incoming"
    internal const val MAX_AGE_MS = 60 * 60 * 1000L
    internal const val MAX_COPY_BYTES = 256L * 1024L * 1024L
    private const val BUFFER_SIZE = 64 * 1024

    /** A readable local path for [uri], or null when it can't be read. Blocking: call off the main thread. */
    fun resolve(context: Context, uri: Uri): String? {
        when (uri.scheme) {
            ContentResolver.SCHEME_FILE -> return uri.path?.takeIf { File(it).canRead() }
            ContentResolver.SCHEME_CONTENT -> Unit
            else -> return null
        }
        (realPath(uri) ?: openedPath(context, uri))?.let { return it }
        val (name, size) = queryMeta(context, uri)
        return copyToCache(
            cacheDir = context.cacheDir,
            rawName = name,
            reportedSize = size,
            openStream = { context.contentResolver.openInputStream(uri) }
        )?.path
    }

    internal fun copyToCache(
        cacheDir: File,
        rawName: String?,
        reportedSize: Long?,
        openStream: () -> InputStream?,
        nowMs: Long = System.currentTimeMillis(),
        maxBytes: Long = MAX_COPY_BYTES
    ): File? {
        if (reportedSize != null && reportedSize > maxBytes) return null
        val root = File(cacheDir, DIR).apply { mkdirs() }
        pruneExpired(root, nowMs)
        val slot = File(root, "$nowMs-${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        val target = File(slot, sanitizeName(rawName))
        return try {
            val stream = openStream() ?: run { slot.deleteRecursively(); return null }
            val copiedOk = stream.use { input -> copyBounded(input, target, maxBytes) }
            if (!copiedOk) {
                slot.deleteRecursively()
                null
            } else {
                target
            }
        } catch (_: Throwable) {
            slot.deleteRecursively()
            null
        }
    }

    internal fun sanitizeName(raw: String?): String =
        raw?.substringAfterLast('/')
            ?.trim()
            ?.takeIf { it.isNotEmpty() && it != "." && it != ".." && '\u0000' !in it }
            ?: "file"

    private fun pruneExpired(root: File, nowMs: Long) {
        val cutoff = nowMs - MAX_AGE_MS
        root.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) child.deleteRecursively()
        }
    }

    private fun copyBounded(input: InputStream, target: File, maxBytes: Long): Boolean {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        target.outputStream().use { out ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) return false
                out.write(buffer, 0, read)
            }
        }
        return true
    }

    /** True for a cache copy made by [resolve]; its folder is private and pruned when stale. */
    fun isCopy(file: File): Boolean {
        val parent = file.parentFile ?: return false
        return (parent.name == DIR && parent.parentFile?.name == "cache") ||
            (parent.parentFile?.name == DIR && parent.parentFile?.parentFile?.name == "cache")
    }

    /** Where "Extract all" puts a cache copy's contents: Downloads, since the cache folder is invisible to the user. */
    fun extractParent(archive: File): File? =
        if (isCopy(archive)) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) else archive.parentFile

    // Files app / DocumentsUI URIs name the file directly ("primary:Download/a.zip"); with all-files access we can read it in place.
    private fun realPath(uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val volume = id.substringBefore(':')
        val inner = id.substringAfter(':', "")
        val base = if (volume.equals("primary", ignoreCase = true)) Environment.getExternalStorageDirectory().path else "/storage/$volume"
        return "$base/$inner".takeIf { File(it).canRead() }
    }

    /** Where the sender's open file lives. Works for MediaStore and other apps' providers, and keeps the file's folder (audio queue). */
    private fun openedPath(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { sharedFile(Os.readlink("/proc/self/fd/${it.fd}"), it.statSize) }
    }.getOrNull()

    /** [path] when it is a readable file of [size] bytes in shared storage; never an app's private folder. */
    internal fun sharedFile(path: String, size: Long, root: String = "/storage/"): String? =
        path.takeIf { it.startsWith(root) && File(it).run { isFile && canRead() && length() == size } }

    private fun queryMeta(context: Context, uri: Uri): Pair<String?, Long?> {
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    if (!c.isNull(0)) name = c.getString(0)
                    if (!c.isNull(1)) size = c.getLong(1).takeIf { it >= 0L }
                }
            }
        }
        return (name ?: uri.lastPathSegment) to size
    }
}
