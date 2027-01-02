package com.aiyu.findex.core.operation

import android.content.Context
import com.aiyu.findex.core.db.PathIndexDao
import com.aiyu.findex.core.db.TrashDao
import com.aiyu.findex.core.db.TrashEntity
import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.core.model.Conflict
import com.aiyu.findex.core.model.FailureReason
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.FileOperationException
import com.aiyu.findex.core.model.OperationProgress
import com.aiyu.findex.core.network.NetworkException
import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.core.network.SmbRepository
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.EncryptionMethod
import net.lingala.zip4j.progress.ProgressMonitor
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs one [FileOperation] on the calling (IO) coroutine, reporting progress.
 * Cancellation is cooperative: cancel the coroutine and the executor stops at the next chunk.
 */
@Singleton
class FileOperationExecutor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trashDao: TrashDao,
    private val smb: SmbRepository,
    private val pathIndex: PathIndexDao,
    private val batchRenamer: BatchRenamer,
    private val imageTransformer: ImageTransformer,
    private val vaultOperations: VaultOperations
) {

    internal companion object {
        const val BUFFER_SIZE = 256 * 1024
        const val REPORT_INTERVAL_MS = 120L
        /** A copy that will replace a file, until it is complete. */
        const val PART_SUFFIX = ".findexpart"
        const val TRASH_DIR = ".FindexTrash"
        const val CONTENT_SCHEME = "content://"
    }

    /** @return every path created or removed, so the caller can refresh MediaStore. */
    suspend fun execute(operation: FileOperation, report: (OperationProgress) -> Unit): List<String> {
        val touched = mutableListOf<String>()
        try {
            val remote = operation.paths().any { SmbPath.parse(it) != null }
            val shared = operation is FileOperation.Copy && operation.sources.any { it.startsWith(CONTENT_SCHEME) }
            when {
                shared && remote -> throw FileOperationException(FailureReason.NOT_SUPPORTED)
                shared -> importShared(operation.id, (operation as FileOperation.Copy).sources, operation.destinationDir, touched, report)
                remote && (operation is FileOperation.Compress || operation is FileOperation.Extract || operation is FileOperation.Restore ||
                    operation is FileOperation.ImageTransform || operation is FileOperation.VaultImport || operation is FileOperation.VaultExport) ->
                    throw FileOperationException(FailureReason.NOT_SUPPORTED)
                remote && operation is FileOperation.Copy -> remoteTransfer(operation.id, operation.sources, operation.destinationDir, operation.conflicts, move = false, touched, report)
                remote && operation is FileOperation.Move -> remoteTransfer(operation.id, operation.sources, operation.destinationDir, operation.conflicts, move = true, touched, report)
                // Network shares have no recycle bin: removing from one is always permanent.
                remote && operation is FileOperation.Trash -> remoteDelete(operation.id, operation.targets, touched, report)
                remote && operation is FileOperation.Delete -> remoteDelete(operation.id, operation.targets, touched, report)
                else -> executeLocal(operation, touched, report)
            }
            return touched
        } catch (e: FileOperationException) {
            throw e
        } catch (e: NetworkException) {
            throw FileOperationException(FailureReason.NETWORK, e)
        } catch (e: SecurityException) {
            throw FileOperationException(FailureReason.ACCESS_DENIED, e)
        } catch (e: IOException) {
            val reason = if (e.message?.contains("ENOSPC") == true) FailureReason.NO_SPACE else FailureReason.UNKNOWN
            throw FileOperationException(reason, e)
        }
    }

    private suspend fun executeLocal(operation: FileOperation, touched: MutableList<String>, report: (OperationProgress) -> Unit) {
        when (operation) {
            is FileOperation.Copy -> transfer(operation.id, operation.sources, operation.destinationDir, operation.conflicts, move = false, touched, report)
            is FileOperation.Move -> transfer(operation.id, operation.sources, operation.destinationDir, operation.conflicts, move = true, touched, report)
            is FileOperation.Delete -> delete(operation.id, operation.targets, touched, report)
                .also { trashDao.deleteByTrashPaths(operation.targets) }
            is FileOperation.Trash -> trash(operation, touched, report)
            is FileOperation.Restore -> restore(operation, touched, report)
            is FileOperation.Clean -> delete(operation.id, operation.targets, touched, report)
            is FileOperation.Compress -> compress(operation, report).also { touched += operation.destinationArchive }
            is FileOperation.Extract -> extract(operation, report)
                .also { File(operation.destinationDir).walkTopDown().mapTo(touched) { it.absolutePath } }
            // BatchRename also lands here for smb:// paths; BatchRenamer handles both.
            is FileOperation.BatchRename -> batchRenamer.run(operation, touched, report)
            is FileOperation.ImageTransform -> imageTransformer.run(operation, touched, report)
            is FileOperation.VaultImport -> vaultOperations.import(operation, touched, report)
            is FileOperation.VaultExport -> vaultOperations.export(operation, touched, report)
            is FileOperation.VaultDelete -> vaultOperations.delete(operation, touched, report)
        }
    }

    private fun FileOperation.paths(): List<String> = when (this) {
        is FileOperation.Copy -> sources + destinationDir
        is FileOperation.Move -> sources + destinationDir
        is FileOperation.Delete -> targets
        is FileOperation.Trash -> targets
        is FileOperation.Clean -> targets
        is FileOperation.Compress -> targets + destinationArchive
        is FileOperation.Extract -> listOf(archivePath, destinationDir)
        is FileOperation.Restore -> emptyList()
        is FileOperation.BatchRename -> renames.map { it.path }
        is FileOperation.ImageTransform -> sources + listOfNotNull(spec.outputDir)
        is FileOperation.VaultImport -> sources
        is FileOperation.VaultExport -> listOf(destinationDir)
        is FileOperation.VaultDelete -> emptyList()
    }

    // region Network (SMB) transfers

    /** A file or folder on the device or on a saved SMB share. [dir] is null until looked up. */
    private sealed interface Node { val name: String }
    private data class LocalNode(val file: File) : Node { override val name: String get() = file.name }
    private data class SmbNode(val id: Long, val inner: String, val dir: Boolean? = null) : Node {
        override val name: String get() = inner.substringAfterLast('/')
    }

    private fun nodeOf(path: String): Node = SmbPath.parse(path)?.let { (id, inner) -> SmbNode(id, inner) } ?: LocalNode(File(path))

    private suspend fun Node.isDir(): Boolean = when (this) {
        is LocalNode -> file.isDirectory
        is SmbNode -> dir ?: (smb.stat(id, inner)?.isDirectory == true)
    }

    private suspend fun Node.exists(): Boolean = when (this) {
        is LocalNode -> file.exists()
        is SmbNode -> smb.stat(id, inner) != null
    }

    private suspend fun Node.children(): List<Node> = when (this) {
        is LocalNode -> file.listFiles()?.map { LocalNode(it) }.orEmpty()
        is SmbNode -> smb.list(id, inner).map { SmbNode(id, SmbPath.parse(it.path)!!.second, it.isDirectory) }
    }

    private fun Node.child(name: String): Node = when (this) {
        is LocalNode -> LocalNode(File(file, name))
        is SmbNode -> SmbNode(id, if (inner.isEmpty()) name else "$inner/$name")
    }

    private suspend fun Node.totalSize(): Long = when (this) {
        is LocalNode -> file.totalSize()
        is SmbNode -> if (isDir()) children().sumOf { it.totalSize() } else smb.stat(id, inner)?.size ?: 0L
    }

    /** Same naming as [uniqueTarget], checked against either file system. */
    private suspend fun Node.uniqueChild(name: String): Node {
        if (this is LocalNode) return LocalNode(uniqueTarget(file, name))
        var candidate = child(name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
        var i = 1
        while (candidate.exists()) candidate = child("$base (${i++})$ext")
        return candidate
    }

    private suspend fun Node.mkdir() = when (this) {
        is LocalNode -> if (!file.exists() && !file.mkdirs()) throw IOException("mkdirs failed: $file") else Unit
        is SmbNode -> smb.mkdir(id, inner)
    }

    private suspend fun Node.remove(isDir: Boolean) = when (this) {
        is LocalNode -> if (!file.deleteRecursively() && file.exists()) throw FileOperationException(FailureReason.ACCESS_DENIED) else Unit
        is SmbNode -> smb.delete(id, inner, isDir)
    }

    private suspend fun <T> Node.read(block: suspend (InputStream) -> T): T = when (this) {
        is LocalNode -> file.inputStream().use { block(it) }
        is SmbNode -> smb.read(id, inner, block)
    }

    private suspend fun <T> Node.write(block: suspend (OutputStream) -> T): T = when (this) {
        is LocalNode -> file.outputStream().use { block(it) }
        is SmbNode -> smb.write(id, inner, block)
    }

    /** Copy / move where the source or destination is on an SMB share. Bytes are streamed; nothing is staged. */
    private suspend fun remoteTransfer(
        id: String,
        sources: List<String>,
        destinationDir: String,
        conflicts: Map<String, Conflict>,
        move: Boolean,
        touched: MutableList<String>,
        report: (OperationProgress) -> Unit
    ) {
        val dest = nodeOf(destinationDir)
        val choices = sources.associate { nodeOf(it) to (conflicts[it] ?: Conflict.KEEP_BOTH) }
        val nodes = sources.map(::nodeOf).filter { it.exists() }
        for (src in nodes) {
            val intoItself = when {
                src is SmbNode && dest is SmbNode -> src.id == dest.id && (dest.inner == src.inner || dest.inner.startsWith(src.inner + "/"))
                src is LocalNode && dest is LocalNode -> dest.file.canonicalPath.startsWith(src.file.canonicalPath + File.separator)
                else -> false
            }
            if (intoItself && src.isDir()) throw FileOperationException(FailureReason.INTO_ITSELF)
        }

        report(OperationProgress(id, isIndeterminate = true))
        val tracker = ProgressTracker(id, nodes.sumOf { it.totalSize() }, totalItems = 0, report)
        for (src in nodes) {
            val srcIsDir = src.isDir()
            val parent = when (src) {
                is LocalNode -> src.file.parentFile?.let { LocalNode(it) }
                is SmbNode -> SmbNode(src.id, src.inner.substringBeforeLast('/', ""))
            }
            if (move && parent == dest) continue
            val choice = choices[src] ?: Conflict.KEEP_BOTH
            val taken = dest.child(src.name)
            if (choice != Conflict.KEEP_BOTH && parent != dest && taken.exists()) {
                mergeNode(src, srcIsDir, taken, choice, move, tracker, touched)
                continue
            }
            val target = dest.uniqueChild(src.name)
            // Same share: let the server move it instead of streaming every byte down and back up.
            if (move && src is SmbNode && target is SmbNode && src.id == target.id) {
                smb.rename(src.id, src.inner, target.inner)
                tracker.addItems(src.name, items = 1, bytes = 0)
                continue
            }
            copyNode(src, srcIsDir, target, tracker)
            if (target is LocalNode) target.file.walkTopDown().mapTo(touched) { it.absolutePath }
            if (move) {
                if (src is LocalNode) src.file.walkTopDown().mapTo(touched) { it.absolutePath }
                src.remove(srcIsDir)
            }
        }
        tracker.finish()
    }

    /** [src] goes onto [target], which exists. */
    private suspend fun mergeNode(
        src: Node, isDir: Boolean, target: Node, choice: Conflict, move: Boolean, tracker: ProgressTracker, touched: MutableList<String>
    ) {
        currentCoroutineContext().ensureActive()
        val targetIsDir = target.isDir()
        when {
            choice == Conflict.SKIP || (!isDir && !targetIsDir && choice == Conflict.MERGE) ->
                return tracker.addItems(src.name, items = 1, bytes = src.totalSize())
            isDir && targetIsDir -> {
                tracker.addItems(src.name, items = 1, bytes = 0)
                for (child in src.children()) {
                    val childIsDir = child.isDir()
                    val childTarget = target.child(child.name)
                    if (childTarget.exists()) mergeNode(child, childIsDir, childTarget, choice, move, tracker, touched)
                    else {
                        copyNode(child, childIsDir, childTarget, tracker)
                        if (childTarget is LocalNode) childTarget.file.walkTopDown().mapTo(touched) { it.absolutePath }
                        if (move) child.removeMoved(childIsDir, touched)
                    }
                }
                // What was skipped stays in the source folder.
                if (move && src.children().isEmpty()) src.removeMoved(isDir = true, touched)
                return
            }
            // A file never replaces a folder, nor the other way round: both stay.
            isDir != targetIsDir -> {
                val parent = when (target) {
                    is LocalNode -> LocalNode(target.file.parentFile!!)
                    is SmbNode -> SmbNode(target.id, target.inner.substringBeforeLast('/', ""))
                }
                val free = parent.uniqueChild(src.name)
                copyNode(src, isDir, free, tracker)
                if (free is LocalNode) free.file.walkTopDown().mapTo(touched) { it.absolutePath }
            }
            else -> {
                // The old file goes only once the new one is complete.
                val part = when (target) {
                    is LocalNode -> LocalNode(partFile(target.file))
                    is SmbNode -> SmbNode(target.id, target.inner + PART_SUFFIX)
                }
                copyNode(src, isDir = false, part, tracker)
                when (target) {
                    is LocalNode -> swapIn((part as LocalNode).file, target.file)
                    is SmbNode -> {
                        smb.delete(target.id, target.inner, isDirectory = false)
                        smb.rename(target.id, (part as SmbNode).inner, target.inner)
                    }
                }
                if (target is LocalNode) touched += target.file.absolutePath
            }
        }
        if (move) src.removeMoved(isDir, touched)
    }

    private suspend fun Node.removeMoved(isDir: Boolean, touched: MutableList<String>) {
        if (this is LocalNode) file.walkTopDown().mapTo(touched) { it.absolutePath }
        remove(isDir)
    }

    private suspend fun copyNode(src: Node, isDir: Boolean, target: Node, tracker: ProgressTracker) {
        currentCoroutineContext().ensureActive()
        if (isDir) {
            target.mkdir()
            tracker.addItems(src.name, items = 1, bytes = 0)
            for (child in src.children()) copyNode(child, child.isDir(), target.child(child.name), tracker)
            return
        }
        try {
            src.read { input ->
                target.write { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        tracker.addBytes(src.name, read.toLong())
                    }
                }
            }
        } catch (e: Throwable) {
            // A half-copied file is worse than none, on either side.
            runCatching { target.remove(isDir = false) }
            throw e
        }
        if (src is LocalNode && target is LocalNode) target.file.setLastModified(src.file.lastModified())
        tracker.addItems(src.name, items = 1, bytes = 0)
    }

    private suspend fun remoteDelete(id: String, targets: List<String>, touched: MutableList<String>, report: (OperationProgress) -> Unit) {
        val nodes = targets.map(::nodeOf).filter { it.exists() }
        report(OperationProgress(id, isIndeterminate = true))
        val tracker = ProgressTracker(id, totalBytes = 0, totalItems = nodes.size, report)
        for (node in nodes) {
            currentCoroutineContext().ensureActive()
            if (node is LocalNode) node.file.walkTopDown().mapTo(touched) { it.absolutePath }
            node.remove(node.isDir())
            tracker.addItems(node.name, items = 1, bytes = 0)
        }
        tracker.finish()
    }

    // endregion

    // region Copy / Move

    private suspend fun transfer(
        id: String,
        sources: List<String>,
        destinationDir: String,
        conflicts: Map<String, Conflict>,
        move: Boolean,
        touched: MutableList<String>,
        report: (OperationProgress) -> Unit
    ) {
        val destDir = File(destinationDir)
        val files = sources.map(::File).filter { it.exists() }
        files.forEach { src ->
            if (src.isDirectory && destDir.canonicalPath.startsWith(src.canonicalPath + File.separator) ||
                src.isDirectory && destDir.canonicalPath == src.canonicalPath
            ) throw FileOperationException(FailureReason.INTO_ITSELF)
        }

        report(OperationProgress(id, isIndeterminate = true))
        val totalBytes = files.sumOf { it.totalSize() }
        val totalItems = files.sumOf { it.walkTopDown().count() }
        val tracker = ProgressTracker(id, totalBytes, totalItems, report)

        for (src in files) {
            // Moving within the same volume is a cheap rename: try that before copying bytes.
            // Moving into the folder the file already lives in is a no-op.
            if (move && src.parentFile?.canonicalPath == destDir.canonicalPath) continue
            val choice = conflicts[src.path] ?: Conflict.KEEP_BOTH
            val taken = File(destDir, src.name)
            if (choice != Conflict.KEEP_BOTH && taken.exists() && src.parentFile?.canonicalPath != destDir.canonicalPath) {
                merge(src, taken, choice, move, tracker, touched)
                continue
            }
            place(src, uniqueTarget(destDir, src.name), move, tracker, touched)
        }
        tracker.finish()
    }

    /** [src] goes onto [target], which exists. */
    private suspend fun merge(src: File, target: File, choice: Conflict, move: Boolean, tracker: ProgressTracker, touched: MutableList<String>) {
        currentCoroutineContext().ensureActive()
        when {
            choice == Conflict.SKIP || (src.isFile && target.isFile && choice == Conflict.MERGE) ->
                tracker.addItems(src.name, items = src.walkTopDown().count(), bytes = src.totalSize())
            src.isDirectory && target.isDirectory -> {
                tracker.addItems(src.name, items = 1, bytes = 0)
                src.listFiles()?.forEach { child ->
                    val childTarget = File(target, child.name)
                    if (childTarget.exists()) merge(child, childTarget, choice, move, tracker, touched)
                    else place(child, childTarget, move, tracker, touched)
                }
                // delete() leaves a folder that still holds skipped files.
                if (move && src.delete()) touched += src.absolutePath
            }
            // A file never replaces a folder, nor the other way round: both stay.
            src.isDirectory != target.isDirectory -> place(src, uniqueTarget(target.parentFile!!, src.name), move, tracker, touched)
            else -> {
                val size = src.length()
                touched += target.absolutePath
                if (move) touched += src.absolutePath
                // On the same volume a rename swaps the file in one step.
                if (move && src.renameTo(target)) tracker.addItems(src.name, items = 1, bytes = size)
                else {
                    val part = partFile(target)
                    copyRecursively(src, part, tracker)
                    swapIn(part, target)
                    if (move && !src.delete()) throw FileOperationException(FailureReason.ACCESS_DENIED)
                }
                if (move) pathIndex.onMoved(src.absolutePath, target.absolutePath)
            }
        }
    }

    /** Copies or moves [src] to [target], which is free. */
    private suspend fun place(src: File, target: File, move: Boolean, tracker: ProgressTracker, touched: MutableList<String>) {
        if (move) src.walkTopDown().mapTo(touched) { it.absolutePath }
        if (move && src.renameTo(target)) {
            pathIndex.onMoved(src.absolutePath, target.absolutePath)
            tracker.addItems(src.name, items = target.walkTopDown().count(), bytes = target.totalSize())
        } else {
            copyRecursively(src, target, tracker)
            if (move && src.deleteRecursively()) pathIndex.onMoved(src.absolutePath, target.absolutePath)
        }
        target.walkTopDown().mapTo(touched) { it.absolutePath }
    }

    private fun partFile(target: File) = uniqueTarget(target.parentFile!!, target.name + PART_SUFFIX)

    /** The finished copy takes the old file's place in one step, so a failure never loses the old file. */
    private fun swapIn(part: File, target: File) {
        if (part.renameTo(target)) return
        part.delete()
        throw FileOperationException(FailureReason.ACCESS_DENIED)
    }

    /**
     * "Save to Findex": copies `content://` URIs another app shared into [destinationDir].
     * shortcut: the read grant lasts while the receiving activity lives; a long import after the user leaves can fail with ACCESS_DENIED.
     */
    private suspend fun importShared(
        id: String,
        uris: List<String>,
        destinationDir: String,
        touched: MutableList<String>,
        report: (OperationProgress) -> Unit
    ) {
        val resolver = context.contentResolver
        val destDir = File(destinationDir)
        report(OperationProgress(id, isIndeterminate = true))
        val entries = uris.map { raw ->
            val uri = android.net.Uri.parse(raw)
            var name: String? = null
            var size = 0L
            resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0)
                    size = if (c.isNull(1)) 0L else c.getLong(1)
                }
            }
            // A sender-chosen name must not climb out of the destination folder.
            Triple(uri, name?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "shared_${System.currentTimeMillis()}", size)
        }
        val tracker = ProgressTracker(id, entries.sumOf { it.third }, entries.size, report)
        for ((uri, name, _) in entries) {
            currentCoroutineContext().ensureActive()
            val target = uniqueTarget(destDir, name)
            try {
                (resolver.openInputStream(uri) ?: throw IOException("no stream: $uri")).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            tracker.addBytes(name, read.toLong())
                        }
                    }
                }
            } catch (e: Throwable) {
                target.delete() // a half-copied file is worse than none
                throw e
            }
            tracker.addItems(name, items = 1, bytes = 0)
            touched += target.absolutePath
        }
        tracker.finish()
    }

    private suspend fun copyRecursively(src: File, target: File, tracker: ProgressTracker) {
        currentCoroutineContext().ensureActive()
        if (src.isDirectory) {
            if (!target.exists() && !target.mkdirs()) throw IOException("mkdirs failed: $target")
            tracker.addItems(src.name, items = 1, bytes = 0)
            src.listFiles()?.forEach { copyRecursively(it, File(target, it.name), tracker) }
            return
        }
        try {
            src.inputStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        tracker.addBytes(src.name, read.toLong())
                    }
                }
            }
        } catch (e: Throwable) {
            target.delete() // a half-copied file is worse than none
            throw e
        }
        target.setLastModified(src.lastModified())
        tracker.addItems(src.name, items = 1, bytes = 0)
    }

    // endregion

    // region Delete

    private suspend fun delete(id: String, targets: List<String>, touched: MutableList<String>, report: (OperationProgress) -> Unit) {
        val files = targets.map(::File).filter { it.exists() }
        report(OperationProgress(id, isIndeterminate = true))
        val tracker = ProgressTracker(id, totalBytes = 0, totalItems = files.sumOf { it.walkTopDown().count() }, report)
        for (root in files) {
            // Bottom-up so folders are empty when their turn comes.
            for (file in root.walkBottomUp()) {
                currentCoroutineContext().ensureActive()
                if (!file.delete() && file.exists()) throw FileOperationException(FailureReason.ACCESS_DENIED)
                touched += file.absolutePath
                tracker.addItems(file.name, items = 1, bytes = 0)
            }
        }
        tracker.finish()
    }

    // endregion

    // region Recycle bin

    private suspend fun trash(operation: FileOperation.Trash, touched: MutableList<String>, report: (OperationProgress) -> Unit) {
        val files = operation.targets.map(::File).filter { it.exists() }
        report(OperationProgress(operation.id, isIndeterminate = true))
        val tracker = ProgressTracker(operation.id, totalBytes = 0, totalItems = files.sumOf { it.walkTopDown().count() }, report)
        val alreadyInBin = mutableListOf<String>()
        for (src in files) {
            currentCoroutineContext().ensureActive()
            val bin = trashDirFor(src)
            // Deleting something that is already in the bin (browsed via hidden files) is permanent.
            if (src.canonicalPath == bin.canonicalPath || src.canonicalPath.startsWith(bin.canonicalPath + File.separator)) {
                alreadyInBin += src.absolutePath
                continue
            }
            val target = uniqueTarget(bin, src.name)
            src.walkTopDown().mapTo(touched) { it.absolutePath }
            moveToTrashWithCleanup(trashDao, src, target, src.totalSize(), operation.id) {
                moveFile(src, target, tracker)
            }
        }
        if (alreadyInBin.isNotEmpty()) {
            delete(operation.id, alreadyInBin, touched) {}
            trashDao.deleteByTrashPaths(alreadyInBin)
        }
        tracker.finish()
    }

    private suspend fun restore(operation: FileOperation.Restore, touched: MutableList<String>, report: (OperationProgress) -> Unit) {
        val entries = operation.ids.chunked(500).flatMap { trashDao.byIds(it) }
        report(OperationProgress(operation.id, isIndeterminate = true))
        val tracker = ProgressTracker(operation.id, totalBytes = 0, totalItems = entries.sumOf { File(it.trashPath).walkTopDown().count() }, report)
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val src = File(entry.trashPath)
            if (!src.exists()) {
                trashDao.delete(entry.id)
                continue
            }
            val original = File(entry.originalPath)
            val parent = original.parentFile ?: throw FileOperationException(FailureReason.ACCESS_DENIED)
            if (!parent.exists() && !parent.mkdirs()) throw FileOperationException(FailureReason.ACCESS_DENIED)
            val target = uniqueTarget(parent, original.name)
            if (!moveFile(src, target, tracker)) throw FileOperationException(FailureReason.ACCESS_DENIED)
            trashDao.delete(entry.id)
            target.walkTopDown().mapTo(touched) { it.absolutePath }
        }
        tracker.finish()
    }

    /** Rename when on the same volume, otherwise copy then delete. False when the source could not be fully removed. */
    private suspend fun moveFile(src: File, target: File, tracker: ProgressTracker): Boolean {
        if (src.renameTo(target)) {
            tracker.addItems(src.name, items = target.walkTopDown().count(), bytes = 0)
            return true
        }
        copyRecursively(src, target, tracker)
        // The copy is kept even if the source is only partly removed, so nothing gets lost.
        return src.deleteRecursively()
    }

    /** `<volume root>/.FindexTrash`, so trashing stays a cheap rename on the same volume. */
    private fun trashDirFor(file: File): File {
        val roots = context.getExternalFilesDirs(null).filterNotNull().map { it.absolutePath.substringBefore("/Android/data/") }
        val root = selectTrashRoot(roots, file)
        val dir = File(root, TRASH_DIR)
        if (!dir.exists() && !dir.mkdirs()) throw FileOperationException(FailureReason.ACCESS_DENIED)
        File(dir, ".nomedia").createNewFile()
        return dir
    }

    // endregion

    // region Archives

    private suspend fun compress(op: FileOperation.Compress, report: (OperationProgress) -> Unit) {
        if (op.format == ArchiveFormat.ZIP) return compressZip(op, report)
        val archive = File(op.destinationArchive)
        val sources = op.targets.map(::File).filter { it.exists() }
        val tracker = ProgressTracker(op.id, totalBytes = sources.sumOf { it.totalSize() }, totalItems = 0, report)
        try {
            when (op.format) {
                ArchiveFormat.SEVEN_Z -> ArchiveCodecs.write7z(sources, archive, tracker::addBytes)
                ArchiveFormat.TAR -> ArchiveCodecs.writeTar(sources, archive, gzip = false, tracker::addBytes)
                ArchiveFormat.TAR_GZ -> ArchiveCodecs.writeTar(sources, archive, gzip = true, tracker::addBytes)
                else -> throw FileOperationException(FailureReason.UNSUPPORTED_ARCHIVE)
            }
        } catch (e: Throwable) {
            archive.delete() // never leave a half-written archive behind
            throw e
        }
        tracker.finish()
    }

    private suspend fun compressZip(op: FileOperation.Compress, report: (OperationProgress) -> Unit) {
        val archive = File(op.destinationArchive)
        val password = op.password?.takeIf { it.isNotEmpty() }
        val zip = ZipFile(archive, password?.toCharArray()).apply { isRunInThread = true }
        val params = ZipParameters().apply {
            if (password != null) {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
                aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
            }
        }
        val sources = op.targets.map(::File).filter { it.exists() }
        val totalBytes = sources.sumOf { it.totalSize() }
        var doneBytes = 0L
        try {
            zip.use {
                for (src in sources) {
                    if (src.isDirectory) zip.addFolder(src, params) else zip.addFile(src, params)
                    awaitMonitor(zip.progressMonitor) { fraction ->
                        val bytes = doneBytes + (src.totalSize() * fraction).toLong()
                        report(OperationProgress(op.id, src.name, processedBytes = bytes, totalBytes = totalBytes))
                    }
                    doneBytes += src.totalSize()
                }
            }
        } catch (e: Throwable) {
            archive.delete() // never leave a half-written archive behind
            throw e
        }
        report(OperationProgress(op.id, processedBytes = totalBytes, totalBytes = totalBytes, isComplete = true))
    }

    private suspend fun extract(op: FileOperation.Extract, report: (OperationProgress) -> Unit) {
        val archive = File(op.archivePath)
        val dest = File(op.destinationDir)
        val created = !dest.exists()
        val format = ArchiveFormat.of(archive.name) ?: throw FileOperationException(FailureReason.UNSUPPORTED_ARCHIVE)
        try {
            dest.mkdirs()
            val tracker = ProgressTracker(op.id, totalBytes = 0, totalItems = 0, report)
            ArchiveCodecs.read(format, archive, dest, op.password, onTotal = { tracker.totalBytes = it }, onBytes = tracker::addBytes)
            tracker.finish()
        } catch (e: Throwable) {
            if (created) dest.deleteRecursively() // no half-extracted folder left behind
            throw e
        }
    }

    /** Polls a zip4j background task, forwarding progress and cancelling it if the coroutine is cancelled. */
    private suspend fun awaitMonitor(monitor: ProgressMonitor, onFraction: (Float) -> Unit) {
        try {
            while (monitor.state == ProgressMonitor.State.BUSY) {
                onFraction(monitor.percentDone / 100f)
                delay(REPORT_INTERVAL_MS)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            monitor.isCancelAllTasks = true
            throw e
        }
        when (monitor.result) {
            ProgressMonitor.Result.ERROR -> {
                val cause = monitor.exception
                if (cause is ZipException) throw cause
                throw IOException(cause)
            }
            ProgressMonitor.Result.CANCELLED -> throw kotlinx.coroutines.CancellationException()
            else -> onFraction(1f)
        }
    }

    // endregion

    private fun File.totalSize(): Long =
        if (isDirectory) walkTopDown().filter { it.isFile }.sumOf { it.length() } else length()

    private class ProgressTracker(
        private val id: String,
        var totalBytes: Long,
        private val totalItems: Int,
        private val report: (OperationProgress) -> Unit
    ) {
        private var bytes = 0L
        private var items = 0
        private var lastReport = 0L

        fun addBytes(name: String, delta: Long) {
            bytes += delta
            maybeReport(name)
        }

        fun addItems(name: String, items: Int, bytes: Long) {
            this.items += items
            this.bytes += bytes
            maybeReport(name)
        }

        fun finish() = report(
            OperationProgress(id, processedBytes = totalBytes, totalBytes = totalBytes, processedItems = totalItems, totalItems = totalItems, isComplete = true)
        )

        private fun maybeReport(name: String) {
            val now = System.currentTimeMillis()
            if (now - lastReport < REPORT_INTERVAL_MS) return
            lastReport = now
            report(OperationProgress(id, name, bytes, totalBytes, items, totalItems))
        }
    }
}

/** `name.ext`, then `name (1).ext`, `name (2).ext`… — never overwrites. */
fun uniqueTarget(dir: File, name: String): File {
    var candidate = File(dir, name)
    if (!candidate.exists()) return candidate
    // Keep multi-part archive suffixes whole: `a (1).tar.gz`, not `a.tar (1).gz`.
    val archiveBase = if (ArchiveFormat.of(name) != null) ArchiveFormat.baseName(name) else null
    val base = archiveBase ?: name.substringBeforeLast('.', name)
    val ext = if (archiveBase != null) name.substring(archiveBase.length)
    else name.substringAfterLast('.', "").let { if (it.isEmpty() || it == name) "" else ".$it" }
    var i = 1
    while (candidate.exists()) candidate = File(dir, "$base (${i++})$ext")
    return candidate
}

internal fun selectTrashRoot(roots: List<String>, file: File): String =
    roots.filter { file.absolutePath.startsWith(it + File.separator) }.maxByOrNull { it.length }
        ?: roots.firstOrNull()
        ?: throw IOException("No external storage root available for recycle bin")

internal suspend fun moveToTrashWithCleanup(
    trashDao: TrashDao,
    src: File,
    target: File,
    size: Long,
    batchId: String,
    move: suspend () -> Boolean
) {
    // Row first: if the process dies mid-move the file is still findable from the bin.
    val rowId = trashDao.insert(
        TrashEntity(
            originalPath = src.absolutePath,
            trashPath = target.absolutePath,
            name = src.name,
            size = size,
            isDirectory = src.isDirectory,
            batchId = batchId
        )
    )
    val moved = try {
        move()
    } catch (t: Throwable) {
        if (src.exists()) runCatching { target.deleteRecursively() }
        if (!target.exists()) withContext(NonCancellable) { runCatching { trashDao.delete(rowId) } }
        throw t
    }
    if (!moved) {
        if (!target.exists()) trashDao.delete(rowId)
        throw FileOperationException(FailureReason.ACCESS_DENIED)
    }
}
