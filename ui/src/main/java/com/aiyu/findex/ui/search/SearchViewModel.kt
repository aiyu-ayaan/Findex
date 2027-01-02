package com.aiyu.findex.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.SortBy
import com.aiyu.findex.core.model.SortSpec
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.model.sortedBy
import com.aiyu.findex.core.operation.OperationManager
import com.aiyu.findex.core.repository.LibraryRepository
import com.aiyu.findex.core.repository.StorageRepository
import com.aiyu.findex.core.search.ContentSearch
import com.aiyu.findex.ui.explorer.FileFilter
import com.aiyu.findex.ui.explorer.filteredBy
import com.aiyu.findex.ui.explorer.keepVisible
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    /** The visible part of [allResults]: what the screen shows, selects and acts on. */
    val results: List<StorageItem> = emptyList(),
    val allResults: List<StorageItem> = emptyList(),
    val sort: SortSpec = SortSpec(SortBy.DATE, ascending = false),
    val filter: FileFilter = FileFilter.NONE,
    val isSearching: Boolean = false,
    val selection: Set<String> = emptySet(),
    /** Looks inside the files instead of at their names. */
    val inContents: Boolean = false,
    /** The text around the hit by file path, for a search in contents. */
    val snippets: Map<String, String> = emptyMap()
)

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val storageRepository: StorageRepository,
    private val libraryRepository: LibraryRepository,
    private val operationManager: OperationManager,
    private val contentSearch: ContentSearch
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private val query = MutableStateFlow("")

    init {
        viewModelScope.launch {
            // Re-run the current query after a delete or move so stale rows disappear.
            val refresh = operationManager.results.map { query.value }
            val inContents = _uiState.map { it.inContents }.distinctUntilChanged()
            merge(query.debounce(250).distinctUntilChanged(), refresh, inContents.drop(1).map { query.value })
                .collectLatest { q ->
                    if (_uiState.value.inContents) searchContents(q) else {
                        val items = storageRepository.search(q)
                        if (q == query.value) _uiState.update { it.copy(allResults = items, snippets = emptyMap(), isSearching = false).arranged() }
                    }
                }
        }
    }

    /** Hits show up while the search goes on. */
    private suspend fun searchContents(q: String) {
        _uiState.update { it.copy(isSearching = q.isNotBlank(), allResults = emptyList(), snippets = emptyMap()).arranged() }
        contentSearch.search(q).collect { hit ->
            if (q == query.value) _uiState.update {
                it.copy(allResults = it.allResults + hit.item, snippets = it.snippets + (hit.item.path to hit.snippet)).arranged()
            }
        }
        if (q == query.value) _uiState.update { it.copy(isSearching = false) }
    }

    fun setInContents(on: Boolean) = _uiState.update {
        it.copy(inContents = on, isSearching = it.query.isNotBlank(), allResults = emptyList(), snippets = emptyMap(), selection = emptySet()).arranged()
    }

    fun onQueryChange(text: String) {
        query.value = text
        _uiState.update { it.copy(query = text, isSearching = text.isNotBlank(), allResults = if (text.isBlank()) emptyList() else it.allResults, selection = emptySet()).arranged() }
    }

    /** Re-runs the current query; a rename is not an operation, so [OperationManager.results] never reports it. */
    fun refresh() {
        val q = query.value
        if (q.isBlank() || _uiState.value.inContents) return
        viewModelScope.launch {
            val items = storageRepository.search(q)
            if (q == query.value) _uiState.update { it.copy(allResults = items).arranged() }
        }
    }

    fun setSort(sort: SortSpec) = _uiState.update { it.copy(sort = sort).arranged() }
    fun setFilter(filter: FileFilter) = _uiState.update { it.copy(filter = filter).arranged() }

    /** Keeps only selected paths that are still visible (deleted, moved and filtered ones drop out). */
    private fun SearchUiState.arranged(): SearchUiState {
        val visible = allResults.filteredBy(filter, keepFolders = false).sortedBy(sort)
        return copy(results = visible, selection = selection.keepVisible(visible))
    }

    fun setSelection(paths: Set<String>) = _uiState.update { it.copy(selection = paths) }
    fun toggle(path: String) = _uiState.update { s -> s.copy(selection = if (path in s.selection) s.selection - path else s.selection + path) }
    fun clearSelection() = _uiState.update { it.copy(selection = emptySet()) }

    fun onOpened(path: String) {
        viewModelScope.launch { libraryRepository.recordOpened(File(path)) }
    }

    fun delete(paths: List<String>, permanent: Boolean) {
        operationManager.enqueue(if (permanent) FileOperation.Delete(paths) else FileOperation.Trash(paths))
    }
}
