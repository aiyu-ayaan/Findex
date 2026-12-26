package com.aiyu.findex.ui.playlist

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.repository.Playlist
import com.aiyu.findex.core.repository.PlaylistRepository
import com.aiyu.findex.ui.navigation.PlaylistRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PlaylistsViewModel @Inject constructor(private val repository: PlaylistRepository) : ViewModel() {
    /** Null until loaded. */
    val playlists: StateFlow<List<Playlist>?> = repository.playlists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun create(name: String, paths: List<String> = emptyList(), then: () -> Unit = {}) = run(then) { repository.create(name, paths) }
    fun rename(id: Long, name: String) = run { repository.rename(id, name) }
    fun delete(id: Long) = run { repository.delete(id) }
    fun add(id: Long, paths: List<String>, then: () -> Unit) = run(then) { repository.add(id, paths) }

    /** [then] runs after the write, so closing the sheet cannot cancel it. */
    private fun run(then: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch { block(); then() }
    }
}

@HiltViewModel
class PlaylistViewModel @Inject constructor(savedStateHandle: SavedStateHandle, private val repository: PlaylistRepository) : ViewModel() {
    val id: Long = savedStateHandle.toRoute<PlaylistRoute>().id

    val name: StateFlow<String> = repository.playlists().map { all -> all.firstOrNull { it.id == id }?.name.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /** Null until loaded. */
    val tracks: StateFlow<List<PlaylistRepository.Track>?> = repository.tracks(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun remove(path: String) {
        viewModelScope.launch { repository.remove(id, path) }
    }
}
