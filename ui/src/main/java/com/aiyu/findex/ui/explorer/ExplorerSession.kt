package com.aiyu.findex.ui.explorer

import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.repository.StorageRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** A folder on the back history; it keeps its volume so Back can cross volumes. */
data class ExplorerPlace(val root: String, val rootName: String, val path: String)

/** Where the Explorer is. [root] is the storage volume or share; up-navigation stops there. */
data class ExplorerLocation(
    val root: String,
    val rootName: String,
    val path: String,
    /** Folders visited before this one, oldest first; Back walks it before going up. */
    val history: List<ExplorerPlace> = emptyList()
)

/**
 * The Explorer's current folder and back history. A singleton so the history survives the Explorer
 * being replaced from Home, search or a tool. In memory only.
 */
@Singleton
class ExplorerSession @Inject constructor(
    private val storageRepository: StorageRepository,
    private val smbRepository: SmbRepository
) {
    private val _location = MutableStateFlow<ExplorerLocation?>(null)
    val location: StateFlow<ExplorerLocation?> = _location.asStateFlow()

    /** A folder picked outside the current listing (Home, search, a category); the folder it leaves goes on the history. */
    suspend fun open(path: String) {
        val target = locate(path)
        _location.update { it?.visit(target.root, target.rootName, target.path) ?: target }
    }

    /** Moves to [path] on the current volume; [record] puts the folder it leaves on the back history. */
    fun setPath(path: String, record: Boolean = true) = _location.update {
        if (record) it?.visit(it.root, it.rootName, path) else it?.copy(path = path)
    }

    /** Steps back through the history. @return false when there is none. */
    fun back(): Boolean {
        val previous = _location.value?.stepBack() ?: return false
        _location.value = previous
        return true
    }

    /** The storage volume [path] lives on becomes the root. */
    private suspend fun locate(path: String): ExplorerLocation {
        SmbPath.parse(path)?.let { (id, _) ->
            val server = smbRepository.server(id)
            return ExplorerLocation(SmbPath.of(id, ""), server?.label ?: path, path)
        }
        val drive = storageRepository.getStorageDrives().first().filter { path.startsWith(it.path) }.maxByOrNull { it.path.length }
        return ExplorerLocation(
            root = drive?.path ?: path,
            rootName = drive?.name ?: File(path).name,
            path = path
        )
    }
}

private const val MAX_HISTORY = 50

/** Moved to [path]; the folder it leaves goes on the back history. */
internal fun ExplorerLocation.visit(root: String, rootName: String, path: String): ExplorerLocation {
    if (path == this.path && root == this.root) return this
    val history = (history + ExplorerPlace(this.root, this.rootName, this.path)).takeLast(MAX_HISTORY)
    return copy(root = root, rootName = rootName, path = path, history = history)
}

/** One step back in the history, or null when there is nowhere to go back to. */
internal fun ExplorerLocation.stepBack(): ExplorerLocation? {
    // An up-navigation can leave the previous entry equal to the current folder; skip it.
    val history = history.dropLastWhile { it.path == path }
    val previous = history.lastOrNull() ?: return null
    return copy(root = previous.root, rootName = previous.rootName, path = previous.path, history = history.dropLast(1))
}
