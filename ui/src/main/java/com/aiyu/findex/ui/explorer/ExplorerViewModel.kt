package com.aiyu.findex.ui.explorer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.model.ActiveOperation
import com.aiyu.findex.core.model.AppSettings
import com.aiyu.findex.core.model.ClipboardContent
import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.OperationResult
import com.aiyu.findex.core.model.SortSpec
import com.aiyu.findex.core.model.SortBy
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.model.sortedBy
import com.aiyu.findex.core.operation.FileClipboard
import com.aiyu.findex.core.operation.OperationManager
import com.aiyu.findex.core.operation.uniqueTarget
import com.aiyu.findex.core.network.NetworkException
import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.repository.LibraryRepository
import com.aiyu.findex.core.repository.Tag
import com.aiyu.findex.core.repository.TagRepository
import com.aiyu.findex.ui.network.messageRes
import com.aiyu.findex.core.repository.StorageRepository
import com.aiyu.findex.core.settings.SettingsRepository
import com.aiyu.findex.core.util.folderChanges
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.navigation.ExplorerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

/** One browsing tab, owned by [TabSession]. [root] is the storage volume the tab lives on; up-navigation stops there. */
data class ExplorerTab(
    val id: Long,
    val root: String,
    val rootName: String,
    val path: String,
    /** Folders this tab came from, oldest first; Back walks it before going up. */
    val history: List<TabPlace> = emptyList()
)

data class ExplorerUiState(
    val tabs: List<ExplorerTab> = emptyList(),
    val activeTab: Int = 0,
    /** The visible part of [allItems]: what the screen shows, selects and acts on. */
    val items: List<StorageItem> = emptyList(),
    val allItems: List<StorageItem> = emptyList(),
    /** Stays on while browsing, until the user clears it; not stored. */
    val filter: FileFilter = FileFilter.NONE,
    /** Folder that [items] belong to; the UI switches content only when this changes. */
    val itemsPath: String? = null,
    val isLoading: Boolean = false,
    val selection: Set<String> = emptySet(),
    val settings: AppSettings = AppSettings(),
    val clipboard: ClipboardContent? = null,
    val activeOperation: ActiveOperation? = null,
    val isBookmarked: Boolean = false,
    val allTags: List<Tag> = emptyList(),
    /** Tags of the current folder's children, by path. */
    val tagsByPath: Map<String, List<Tag>> = emptyMap(),
    /** Direction of the last folder change, for the shared-axis animation. */
    val forward: Boolean = true,
    /** File shown in the list-detail pane on wide windows. */
    val focused: String? = null
) {
    val focusedItem: StorageItem? get() = focused?.let { f -> items.firstOrNull { it.path == f } }
    /** The active tab browses an SMB share: no bin, archives or external share there. */
    val isNetwork: Boolean get() = tab?.let { SmbPath.parse(it.root) != null } ?: false
    val tab: ExplorerTab? get() = tabs.getOrNull(activeTab)
    val inSelection: Boolean get() = selection.isNotEmpty()
    val canGoBack: Boolean get() = tab?.history?.any { it.path != tab?.path } == true
    val selectedItems: List<StorageItem> get() = items.filter { it.path in selection }
}

data class FileDetails(val item: StorageItem, val totalBytes: Long, val fileCount: Int, val folderCount: Int)

/** Folder totals for the details sheet; shared by every screen that shows it. */
suspend fun loadFileDetails(item: StorageItem): FileDetails = withContext(Dispatchers.IO) {
    // Walking a share for folder totals would mean many round trips; show what the listing gave.
    if (SmbPath.parse(item.path) != null) return@withContext FileDetails(item, item.size, if (item.isDirectory) 0 else 1, 0)
    val file = File(item.path)
    if (!file.isDirectory) return@withContext FileDetails(item, file.length(), 1, 0)
    var bytes = 0L
    var files = 0
    var folders = 0
    file.walkTopDown().forEach { if (it.isFile) { files++; bytes += it.length() } else if (it != file) folders++ }
    FileDetails(item, bytes, files, folders)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ExplorerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val storageRepository: StorageRepository,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val clipboard: FileClipboard,
    private val operationManager: OperationManager,
    private val tabSession: TabSession,
    private val smbRepository: SmbRepository,
    private val tagRepository: TagRepository
) : ViewModel() {

    private val startPath: String? = savedStateHandle.toRoute<ExplorerRoute>().path
        // Applied once: after process death the tab may have moved on from it.
        ?.takeIf { savedStateHandle.get<Boolean>(KEY_START_APPLIED) != true }
        .also { savedStateHandle[KEY_START_APPLIED] = true }

    private val _uiState = MutableStateFlow(ExplorerUiState())
    val uiState: StateFlow<ExplorerUiState> = _uiState.asStateFlow()

    private val _remoteReady = Channel<Pair<File, Boolean>>(Channel.BUFFERED)
    /** A network file pulled into the cache; the flag is true to share it instead of opening it. */
    val remoteReady = _remoteReady.receiveAsFlow()

    private val _downloading = MutableStateFlow<String?>(null)
    val downloading: StateFlow<String?> = _downloading.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    /** One-shot snackbar messages (string resource ids). */
    val messages = _messages.receiveAsFlow()

    private var loadJob: Job? = null

    // Recently visited listings: going back or switching tabs renders instantly, then refreshes.
    private val listingCache = object : LinkedHashMap<String, List<StorageItem>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<StorageItem>>?) = size > 48
    }

    init {
        viewModelScope.launch {
            val initialSettings = settingsRepository.settings.first()
            _uiState.update { it.copy(settings = initialSettings) }
            // A path opens (or focuses) a tab; no path resumes the open tabs, starting fresh if there are none.
            tabSession.awaitRestored()
            when {
                startPath != null -> tabSession.open(startPath, reuseOpen = initialSettings.tabBrowsing)
                tabSession.state.value.tabs.isEmpty() -> tabSession.newTab(storageRepository.getStorageDrives().first().first().path)
            }
            launch {
                tabSession.state.collect { tabs ->
                    // Every tab was closed from the Tabs screen while this explorer sat underneath.
                    if (tabs.tabs.isEmpty()) {
                        tabSession.newTab(storageRepository.getStorageDrives().first().first().path)
                        return@collect
                    }
                    val previous = _uiState.value.tab
                    _uiState.update { it.copy(tabs = tabs.tabs, activeTab = tabs.active) }
                    val now = tabs.tab
                    if (now?.id != previous?.id) _uiState.update { it.copy(selection = emptySet()) }
                    if (now?.id != previous?.id || now?.path != previous?.path) load()
                }
            }
            settingsRepository.settings.collect { settings ->
                val reload = settings.showHidden != _uiState.value.settings.showHidden || settings.sort != _uiState.value.settings.sort
                _uiState.update { it.copy(settings = settings) }
                if (reload) load()
            }
        }
        watchFolder()
        viewModelScope.launch { clipboard.content.collect { c -> _uiState.update { it.copy(clipboard = c) } } }
        viewModelScope.launch { operationManager.active.collect { a -> _uiState.update { it.copy(activeOperation = a) } } }
        viewModelScope.launch {
            operationManager.results.collect { if (it !is OperationResult.Cancelled) load(showLoading = false) }
        }
        viewModelScope.launch { tagRepository.tags().collect { t -> _uiState.update { it.copy(allTags = t) } } }
        viewModelScope.launch {
            _uiState.map { it.tab?.path }.distinctUntilChanged()
                .flatMapLatest { path -> if (path == null) kotlinx.coroutines.flow.flowOf(emptyMap()) else tagRepository.tagsInFolder(path) }
                .collect { m -> _uiState.update { it.copy(tagsByPath = m) } }
        }
        viewModelScope.launch {
            _uiState.map { it.tab?.path }.distinctUntilChanged()
                .flatMapLatest { path -> libraryRepository.isBookmarked(path ?: "") }
                .collect { b -> _uiState.update { it.copy(isBookmarked = b) } }
        }
        viewModelScope.launch {
            _uiState.map { it.tab }.distinctUntilChangedBy { it?.path }.collectLatest { tab -> tab?.let { recordRecentFolder(it) } }
        }
    }

    /** Another app added, changed or removed something in the folder on screen. Also read again on returning to the screen. */
    private fun watchFolder() = viewModelScope.launch {
        combine(
            _uiState.map { it.tab?.path }.distinctUntilChanged(),
            _uiState.subscriptionCount.map { it > 0 }.distinctUntilChanged()
        ) { path, visible -> path.takeIf { visible } }
            .flatMapLatest { path -> if (path == null) emptyFlow() else folderChanges(path).onStart { if (_uiState.value.itemsPath == path) emit(Unit) } }
            .collect { load(showLoading = false) }
    }

    /** Folders only passed through on the way to another one don't count as recent. */
    private suspend fun recordRecentFolder(tab: ExplorerTab) {
        if (SmbPath.parse(tab.path) != null || tab.path == tab.root) return
        delay(RECENT_AFTER_MS)
        libraryRepository.recordFolder(File(tab.path))
    }

    fun load(showLoading: Boolean = true) {
        val tab = _uiState.value.tab ?: return
        val settings = _uiState.value.settings
        val withAdded = _uiState.value.needsDateAdded
        val key = "${tab.path}|${settings.showHidden}|${settings.sort}|$withAdded"
        loadJob?.cancel()
        listingCache[key]?.let { cached -> publish(tab.path, cached) }
        loadJob = viewModelScope.launch {
            // Only show a spinner when the folder is slow; fast folders just appear.
            val spinner = if (showLoading && key !in listingCache) launch {
                delay(200)
                _uiState.update { it.copy(isLoading = true) }
            } else null
            val items = try {
                storageRepository.getFilesInDirectory(tab.path, settings.showHidden, withAdded).sortedBy(settings.sort)
            } catch (e: NetworkException) {
                spinner?.cancel()
                _uiState.update { it.copy(isLoading = false) }
                _messages.send(e.error.messageRes())
                return@launch
            }
            spinner?.cancel()
            listingCache[key] = items
            publish(tab.path, items)
        }
    }

    /** Also drops selections of items that vanished (deleted, moved elsewhere, filtered out). */
    private fun ExplorerUiState.refiltered(): ExplorerUiState {
        val visible = allItems.filteredBy(filter, keepFolders = true)
        return copy(items = visible, selection = selection.keepVisible(visible))
    }

    private val ExplorerUiState.needsDateAdded: Boolean get() = settings.sort.by == SortBy.ADDED || filter.addedWithinDays != null

    fun setFilter(filter: FileFilter) {
        val had = _uiState.value.needsDateAdded
        _uiState.update { it.copy(filter = filter).refiltered() }
        // The listing was read without dates added; read it again with them.
        if (!had && _uiState.value.needsDateAdded) load(showLoading = false)
    }

    private fun publish(path: String, items: List<StorageItem>) {
        _uiState.update { state ->
            state.copy(allItems = items, itemsPath = path, isLoading = false).refiltered()
        }
    }

    // region Navigation

    private fun setPath(path: String, forward: Boolean) {
        _uiState.update { it.copy(selection = emptySet(), forward = forward, focused = null) }
        tabSession.setActivePath(path) // the session collector reloads
    }

    fun openFolder(path: String) = setPath(path, forward = true)

    // Scroll (first visible index, offset) per (tab id, folder); only folders still on the tab's path are kept.
    private val scrollPositions = HashMap<Pair<Long, String>, Pair<Int, Int>>()

    fun scrollFor(tabId: Long, path: String): Pair<Int, Int> {
        pruneScroll(tabId)
        return scrollPositions[tabId to path] ?: (0 to 0)
    }

    /** Saved only while [path] is the tab's folder or one of its parents, so a folder left by going up starts at the top next time. */
    fun saveScroll(tabId: Long, path: String, index: Int, offset: Int) {
        pruneScroll(tabId)
        val current = _uiState.value.tabs.firstOrNull { it.id == tabId }?.path ?: return
        if (current.isSameOrInside(path)) scrollPositions[tabId to path] = index to offset
    }

    private fun pruneScroll(tabId: Long) {
        val current = _uiState.value.tabs.firstOrNull { it.id == tabId }?.path
        scrollPositions.keys.removeAll { (id, path) -> id == tabId && (current == null || !current.isSameOrInside(path)) }
    }

    private fun String.isSameOrInside(folder: String) = this == folder || startsWith("$folder/")

    fun jumpTo(path: String) {
        val current = _uiState.value.tab?.path ?: return
        if (path != current) setPath(path, forward = path.length > current.length)
    }

    /** Back through the folders of this visit. @return false when none is left: the screen closes. */
    fun back(): Boolean {
        _uiState.update { it.copy(selection = emptySet(), forward = false, focused = null) }
        return tabSession.back()
    }

    fun onFileOpened(path: String) {
        if (SmbPath.parse(path) != null) return // recents reopen local files only
        viewModelScope.launch { libraryRepository.recordOpened(File(path)) }
    }

    /** Pulls a network file into the cache, then [remoteReady] hands it to a viewer (or the share sheet). */
    fun openRemote(item: StorageItem, share: Boolean = false) {
        val (id, inner) = SmbPath.parse(item.path) ?: return
        if (_downloading.value != null) return
        _downloading.value = item.name
        viewModelScope.launch {
            try {
                _remoteReady.send(smbRepository.download(id, inner, item.size) to share)
            } catch (e: NetworkException) {
                _messages.send(e.error.messageRes())
            } finally {
                _downloading.value = null
            }
        }
    }

    // endregion

    // region Tabs

    fun addTab() = tabSession.duplicateActive()

    fun focus(path: String?) = _uiState.update { it.copy(focused = path) }

    /** Opens [path] in a new tab and switches to it; the tab strip shows where it went. */
    fun openInNewTab(path: String) {
        clearSelection()
        viewModelScope.launch { tabSession.newTab(path, fromActive = true) }
    }

    fun selectTab(index: Int) = tabSession.select(index)

    /** Swipe on the listing (ES File Explorer style): [step] +1 is the next tab, -1 the previous one. */
    fun swipeTab(step: Int) {
        val target = _uiState.value.activeTab + step
        if (target !in _uiState.value.tabs.indices) return
        _uiState.update { it.copy(forward = step > 0, focused = null) }
        tabSession.select(target)
    }

    /** The Explorer keeps its last tab; closing everything is done from the Tabs screen. */
    fun closeTab(index: Int) {
        if (_uiState.value.tabs.size > 1) tabSession.close(index)
    }

    // endregion

    // region Selection

    fun toggleSelection(path: String) = _uiState.update { s ->
        s.copy(selection = if (path in s.selection) s.selection - path else s.selection + path)
    }

    fun setSelection(paths: Set<String>) = _uiState.update { it.copy(selection = paths) }

    fun selectAll() = _uiState.update { s -> s.copy(selection = s.items.mapTo(HashSet()) { it.path }) }

    fun clearSelection() = _uiState.update { it.copy(selection = emptySet()) }

    // endregion

    // region Clipboard & operations

    fun copySelection(paths: Collection<String> = _uiState.value.selection) {
        clipboard.copy(paths.toList())
        clearSelection()
        _messages.trySend(R.string.clipboard_copied_hint)
    }

    fun cutSelection(paths: Collection<String> = _uiState.value.selection) {
        clipboard.cut(paths.toList())
        clearSelection()
        _messages.trySend(R.string.clipboard_cut_hint)
    }

    fun paste() {
        val tab = _uiState.value.tab ?: return
        clipboard.paste(tab.path)
    }

    fun clearClipboard() = clipboard.clear()

    fun delete(paths: Collection<String>, permanent: Boolean) {
        operationManager.enqueue(if (permanent) FileOperation.Delete(paths.toList()) else FileOperation.Trash(paths.toList()))
        clearSelection()
    }

    fun compress(paths: Collection<String>, archiveName: String, password: String?, format: ArchiveFormat) {
        val tab = _uiState.value.tab ?: return
        val name = archiveName.trim().removeSuffix(".${format.extension}").ifEmpty { return }
        val target = uniqueTarget(File(tab.path), "$name.${format.extension}")
        operationManager.enqueue(FileOperation.Compress(paths.toList(), target.absolutePath, password, format))
        clearSelection()
    }

    fun extract(archivePath: String, password: String?) {
        val archive = File(archivePath)
        val dest = uniqueTarget(archive.parentFile ?: return, ArchiveFormat.baseName(archive.name))
        operationManager.enqueue(FileOperation.Extract(archivePath, dest.absolutePath, password))
    }

    fun cancelOperation() = operationManager.cancelCurrent()

    fun rename(path: String, newName: String) {
        viewModelScope.launch {
            if (storageRepository.rename(path, newName) == null) _messages.send(R.string.error_rename)
            clearSelection()
            load(showLoading = false)
        }
    }

    fun createFolder(name: String) {
        val tab = _uiState.value.tab ?: return
        viewModelScope.launch {
            val created = storageRepository.createFolder(tab.path, name)
            if (created == null) _messages.send(R.string.error_new_folder) else load(showLoading = false)
        }
    }

    /** Creates an empty file in the current folder. */
    fun createFile(name: String) {
        val tab = _uiState.value.tab ?: return
        viewModelScope.launch {
            val created = storageRepository.createFile(tab.path, name)
            if (created == null) _messages.send(R.string.error_new_file) else load(showLoading = false)
        }
    }

    /** Toggles the current folder's bookmark. */
    fun toggleBookmark() {
        val tab = _uiState.value.tab ?: return
        toggleBookmark(tab.path, _uiState.value.isBookmarked)
    }

    fun toggleBookmark(path: String, bookmarked: Boolean) {
        // A volume root is named after the drive ("Internal storage"), not its mount folder ("0").
        val name = _uiState.value.tabs.firstOrNull { it.root == path }?.rootName ?: File(path).name
        viewModelScope.launch {
            libraryRepository.toggleBookmark(path, name, bookmarked)
            _messages.send(if (bookmarked) R.string.bookmark_removed else R.string.bookmark_added)
        }
    }

    /** Tag ids carried by every one of [paths]. */
    suspend fun commonTagIds(paths: List<String>): Set<Long> =
        paths.map { tagRepository.tagIdsFor(it) }.reduceOrNull { a, b -> a intersect b } ?: emptySet()

    /** [initial] is what the picker opened with; only differences are written, partial tags on a multi-selection stay. */
    fun applyTags(paths: List<String>, initial: Set<Long>, checked: Set<Long>) {
        viewModelScope.launch { tagRepository.apply(paths, add = checked - initial, remove = initial - checked) }
        clearSelection()
    }

    fun createTag(name: String, colorIndex: Int) {
        viewModelScope.launch { tagRepository.create(name, colorIndex) }
    }

    suspend fun details(item: StorageItem): FileDetails = loadFileDetails(item)

    // endregion

    // region Settings

    fun setSort(sort: SortSpec) = viewModelScope.launch { settingsRepository.setSort(sort) }

    fun setGridView(grid: Boolean) = viewModelScope.launch { settingsRepository.setGridView(grid) }

    fun setShowHidden(show: Boolean) = viewModelScope.launch { settingsRepository.setShowHidden(show) }

    // endregion

    private companion object {
        const val KEY_START_APPLIED = "start_applied"
        const val RECENT_AFTER_MS = 1_500L
    }
}
