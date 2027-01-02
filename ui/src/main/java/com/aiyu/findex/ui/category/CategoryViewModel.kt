package com.aiyu.findex.ui.category

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.OperationResult
import com.aiyu.findex.core.model.SortBy
import com.aiyu.findex.core.model.SortSpec
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.model.sortedBy
import com.aiyu.findex.core.operation.OperationManager
import com.aiyu.findex.core.repository.LibraryRepository
import com.aiyu.findex.core.repository.StorageRepository
import com.aiyu.findex.ui.explorer.FileFilter
import com.aiyu.findex.ui.explorer.filteredBy
import com.aiyu.findex.ui.explorer.keepVisible
import com.aiyu.findex.ui.navigation.CategoryRoute
import com.aiyu.findex.core.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class CategoryUiState(
    val category: FileCategory,
    /** The sorted, visible part of [allItems]: what the screen shows, selects and acts on. */
    val items: List<StorageItem> = emptyList(),
    val allItems: List<StorageItem> = emptyList(),
    val sort: SortSpec = SortSpec(SortBy.DATE, ascending = false),
    val filter: FileFilter = FileFilter.NONE,
    val isLoading: Boolean = true,
    val selection: Set<String> = emptySet(),
    val gridView: Boolean = category == FileCategory.PHOTOS || category == FileCategory.VIDEOS,
    val photoNames: Boolean = true
) {
    val isMedia: Boolean get() = category == FileCategory.PHOTOS || category == FileCategory.VIDEOS
    val totalBytes: Long get() = items.sumOf { it.size }
}

@HiltViewModel
class CategoryViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val storageRepository: StorageRepository,
    private val libraryRepository: LibraryRepository,
    private val operationManager: OperationManager,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    private val category = FileCategory.valueOf(savedStateHandle.toRoute<CategoryRoute>().category)
    private val _uiState = MutableStateFlow(CategoryUiState(category))
    val uiState: StateFlow<CategoryUiState> = _uiState.asStateFlow()

    init {
        load()
        viewModelScope.launch { settingsRepository.settings.collect { s -> _uiState.update { it.copy(photoNames = s.photoNames) } } }
        viewModelScope.launch { operationManager.results.collect { if (it is OperationResult.Success) load() } }
    }

    fun load() {
        viewModelScope.launch {
            // MediaStore can lag behind deletes; drop entries whose file is gone.
            val items = withContext(Dispatchers.IO) { storageRepository.getCategoryFiles(category).filter { File(it.path).exists() } }
            _uiState.update { it.copy(allItems = items, isLoading = false).arranged() }
        }
    }

    fun setSort(sort: SortSpec) = _uiState.update { it.copy(sort = sort).arranged() }
    fun setFilter(filter: FileFilter) = _uiState.update { it.copy(filter = filter).arranged() }

    private fun CategoryUiState.arranged(): CategoryUiState {
        val visible = allItems.filteredBy(filter, keepFolders = false).sortedBy(sort)
        return copy(items = visible, selection = selection.keepVisible(visible))
    }

    fun togglePhotoNames() { viewModelScope.launch { settingsRepository.setPhotoNames(!_uiState.value.photoNames) } }
    fun toggleGrid() = _uiState.update { it.copy(gridView = !it.gridView) }
    fun setSelection(paths: Set<String>) = _uiState.update { it.copy(selection = paths) }
    fun toggle(path: String) = _uiState.update { s -> s.copy(selection = if (path in s.selection) s.selection - path else s.selection + path) }
    fun selectAll() = _uiState.update { s -> s.copy(selection = s.items.mapTo(HashSet()) { it.path }) }
    fun clearSelection() = _uiState.update { it.copy(selection = emptySet()) }


    fun delete(paths: List<String>, permanent: Boolean) {
        operationManager.enqueue(if (permanent) FileOperation.Delete(paths) else FileOperation.Trash(paths))
        clearSelection()
    }

    fun onOpened(path: String) {
        viewModelScope.launch { libraryRepository.recordOpened(File(path)) }
    }
}
