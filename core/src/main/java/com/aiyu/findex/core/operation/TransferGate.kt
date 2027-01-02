package com.aiyu.findex.core.operation

import com.aiyu.findex.core.model.Conflict
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.repository.StorageRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** A source whose name is taken in the destination folder. */
data class NameConflict(val source: StorageItem, val existing: StorageItem)

/** A copy or move that waits for the user. */
sealed interface PendingTransfer {
    val sources: List<String>
    val destinationDir: String

    /** Files were dropped: copy or move them? */
    data class Dropped(override val sources: List<String>, override val destinationDir: String) : PendingTransfer

    /** Names are taken: what happens to each of [conflicts]? */
    data class Conflicts(
        override val sources: List<String>,
        override val destinationDir: String,
        val move: Boolean,
        val conflicts: List<NameConflict>,
        internal val onStarted: () -> Unit
    ) : PendingTransfer
}

/** The way into the operation queue for every copy and move: asks first when a name is taken in the destination. */
@Singleton
class TransferGate @Inject constructor(
    private val storageRepository: StorageRepository,
    private val operationManager: OperationManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _pending = MutableStateFlow<PendingTransfer?>(null)
    val pending: StateFlow<PendingTransfer?> = _pending.asStateFlow()

    /** [onStarted] runs once the transfer is accepted, not when the user cancels. */
    fun submit(sources: List<String>, destinationDir: String, move: Boolean, onStarted: () -> Unit = {}) {
        scope.launch {
            val conflicts = sources.mapNotNull { path ->
                // Shared content:// files have no name yet; pasting into the same folder always numbers the copy.
                if (path.startsWith("content://") || parentOf(path) == destinationDir.trimEnd('/')) return@mapNotNull null
                val existing = storageRepository.getItem(destinationDir.trimEnd('/') + "/" + path.substringAfterLast('/')) ?: return@mapNotNull null
                storageRepository.getItem(path)?.let { NameConflict(it, existing) }
            }
            if (conflicts.isEmpty()) start(sources, destinationDir, move, emptyMap(), onStarted)
            else _pending.value = PendingTransfer.Conflicts(sources, destinationDir, move, conflicts, onStarted)
        }
    }

    fun drop(sources: List<String>, destinationDir: String) {
        if (canDrop(sources, destinationDir)) _pending.value = PendingTransfer.Dropped(sources, destinationDir)
    }

    /** [choices] by source path. */
    fun resolve(pending: PendingTransfer.Conflicts, choices: Map<String, Conflict>) {
        _pending.value = null
        start(pending.sources, pending.destinationDir, pending.move, choices, pending.onStarted)
    }

    fun cancel() { _pending.value = null }

    private fun start(sources: List<String>, destinationDir: String, move: Boolean, choices: Map<String, Conflict>, onStarted: () -> Unit) {
        onStarted()
        val wanted = sources.filter { choices[it] != Conflict.SKIP }
        if (wanted.isEmpty()) return
        operationManager.enqueue(
            if (move) FileOperation.Move(wanted, destinationDir, choices) else FileOperation.Copy(wanted, destinationDir, choices)
        )
    }

    companion object {
        private fun parentOf(path: String) = path.trimEnd('/').substringBeforeLast('/')

        /** False when the files already are in [destinationDir], or it is one of them or inside one of them. */
        fun canDrop(sources: List<String>, destinationDir: String): Boolean {
            val dest = destinationDir.trimEnd('/')
            return sources.isNotEmpty() && sources.none { dest == it || dest.startsWith("$it/") } && sources.any { parentOf(it) != dest }
        }
    }
}
