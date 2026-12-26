package com.aiyu.findex.ui.tools

import androidx.compose.ui.state.ToggleableState
import com.aiyu.findex.core.scanner.ScanGroup

data class CleanUiState<T>(
    val isScanning: Boolean = true,
    val groups: List<ScanGroup<T>> = emptyList(),
    /** Paths to clean. */
    val selected: Set<String> = emptySet()
) {
    val selectedPaths: List<String> by lazy { groups.flatMap { g -> g.files.map { it.path } }.filter { it in selected }.distinct() }
    val selectedBytes: Long by lazy { groups.flatMap { it.files }.distinctBy { it.path }.filter { it.path in selected }.sumOf { it.size } }

    fun checkOf(group: ScanGroup<T>): ToggleableState = when (group.files.count { it.path in selected }) {
        0 -> ToggleableState.Off
        group.files.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }

    /** All of [paths] off when every one is on, otherwise all on. */
    fun toggled(paths: Collection<String>): CleanUiState<T> =
        copy(selected = if (selected.containsAll(paths)) selected - paths.toSet() else selected + paths)
}

/** Messengers keep what the user sent in a "Sent" folder next to what they received. */
fun isSentMedia(path: String): Boolean = "/Sent/" in path
