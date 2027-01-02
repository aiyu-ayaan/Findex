package com.aiyu.findex.ui.tools

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aiyu.findex.core.model.CategoryStat
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.OperationResult
import com.aiyu.findex.core.model.StorageDrive
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.operation.OperationManager
import com.aiyu.findex.core.repository.StorageRepository
import com.aiyu.findex.core.scanner.AppJunkScanner
import com.aiyu.findex.core.scanner.AppJunkType
import com.aiyu.findex.core.scanner.AppSizeScanner
import com.aiyu.findex.core.scanner.AppMediaType
import com.aiyu.findex.core.scanner.DuplicateSet
import com.aiyu.findex.core.scanner.JunkType
import com.aiyu.findex.core.scanner.MediaApp
import com.aiyu.findex.core.scanner.ScanGroup
import com.aiyu.findex.core.scanner.StorageScanner
import com.aiyu.findex.core.scanner.WhatsAppMediaType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Scan → pick groups or single files → clean through the foreground service → rescan. */
abstract class CleanViewModel<T>(
    private val operationManager: OperationManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(CleanUiState<T>())
    val uiState: StateFlow<CleanUiState<T>> = _uiState.asStateFlow()

    protected abstract suspend fun scan(): List<ScanGroup<T>>
    protected open fun defaultSelected(groups: List<ScanGroup<T>>): Set<T> = groups.map { it.type }.toSet()

    init {
        viewModelScope.launch { operationManager.results.collect { if (it is OperationResult.Success && it.operation is FileOperation.Clean) rescan() } }
    }

    fun rescan() {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val groups = scan()
            _uiState.update { CleanUiState(isScanning = false, groups = groups, selected = defaultSelected(groups).let { types ->
                groups.filter { it.type in types }.flatMapTo(HashSet()) { g -> g.files.map { it.path } }
            }) }
        }
    }

    fun toggle(paths: Collection<String>) = _uiState.update { it.toggled(paths) }

    fun clean() {
        val paths = _uiState.value.selectedPaths
        if (paths.isNotEmpty()) operationManager.enqueue(FileOperation.Clean(paths))
    }
}

@HiltViewModel
class CleanerViewModel @Inject constructor(
    private val scanner: StorageScanner,
    operationManager: OperationManager
) : CleanViewModel<JunkType>(operationManager) {
    init { rescan() }
    override suspend fun scan() = scanner.scanJunk()
    // APKs might still be wanted and empty files can be placeholders; let the user opt in.
    override fun defaultSelected(groups: List<ScanGroup<JunkType>>) = groups.map { it.type }.toSet() - JunkType.APK_FILES - JunkType.ZERO_BYTE_FILES
}

@HiltViewModel
class WhatsAppViewModel @Inject constructor(
    private val scanner: StorageScanner,
    operationManager: OperationManager
) : CleanViewModel<WhatsAppMediaType>(operationManager) {
    init { rescan() }
    override suspend fun scan() = scanner.scanWhatsApp()
    // Personal media is opt-in; nothing is pre-selected.
    override fun defaultSelected(groups: List<ScanGroup<WhatsAppMediaType>>) = emptySet<WhatsAppMediaType>()
}

/** Telegram / Instagram media, same flow as [WhatsAppViewModel]. */
abstract class AppMediaViewModel(
    val app: MediaApp,
    private val scanner: StorageScanner,
    operationManager: OperationManager
) : CleanViewModel<AppMediaType>(operationManager) {
    init { rescan() }
    override suspend fun scan() = scanner.scanAppMedia(app)
    override fun defaultSelected(groups: List<ScanGroup<AppMediaType>>) = emptySet<AppMediaType>()
}

@HiltViewModel
class TelegramViewModel @Inject constructor(scanner: StorageScanner, operationManager: OperationManager) :
    AppMediaViewModel(MediaApp.TELEGRAM, scanner, operationManager)

@HiltViewModel
class InstagramViewModel @Inject constructor(scanner: StorageScanner, operationManager: OperationManager) :
    AppMediaViewModel(MediaApp.INSTAGRAM, scanner, operationManager)

@HiltViewModel
class AppCleanerViewModel @Inject constructor(
    private val scanner: AppJunkScanner,
    operationManager: OperationManager
) : CleanViewModel<AppJunkType>(operationManager) {
    init { rescan() }
    override suspend fun scan() = scanner.scan()
    // A removed app's folder can hold its media (WhatsApp keeps everything in Android/media); opt-in.
    override fun defaultSelected(groups: List<ScanGroup<AppJunkType>>) = groups.map { it.type }.toSet() - AppJunkType.LEFTOVERS
}

data class AnalyzerUiState(
    val drive: StorageDrive? = null,
    val stats: Map<FileCategory, CategoryStat> = emptyMap(),
    val largest: List<StorageItem> = emptyList(),
    val isScanning: Boolean = true,
    val appAccess: Boolean = true,
    /** Null while unknown: not scanned yet, or no access. */
    val appBytes: Long? = null
) {
    val categorizedBytes: Long get() = stats.values.sumOf { it.bytes }
    val otherBytes: Long get() = ((drive?.usedBytes ?: 0L) - categorizedBytes - (appBytes ?: 0L)).coerceAtLeast(0L)
}

@HiltViewModel
class AnalyzerViewModel @Inject constructor(
    private val storageRepository: StorageRepository,
    private val scanner: StorageScanner,
    private val appSizes: AppSizeScanner
) : ViewModel() {
    private var appJob: Job? = null
    private val _uiState = MutableStateFlow(AnalyzerUiState())
    val uiState: StateFlow<AnalyzerUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val drive = storageRepository.getStorageDrives().first().firstOrNull()
            val stats = storageRepository.getCategoryStats()
            _uiState.update { it.copy(drive = drive, stats = stats) }
            val largest = scanner.largestFiles()
            _uiState.update { it.copy(largest = largest, isScanning = false) }
        }
    }

    /** Also run on every return to the screen: access is granted in system settings. */
    fun refreshApps() {
        val access = appSizes.hasAccess()
        _uiState.update { it.copy(appAccess = access, appBytes = it.appBytes.takeIf { access }) }
        // Scanned again each time: the user may just have cleared or removed an app. The old total stays meanwhile.
        if (!access || appJob?.isActive == true) return
        appJob = viewModelScope.launch {
            val total = appSizes.scan().sumOf { it.bytes }
            _uiState.update { it.copy(appBytes = total) }
        }
    }
}

data class DuplicatesUiState(
    val isScanning: Boolean = true,
    val sets: List<DuplicateSet> = emptyList(),
    /** Paths marked for deletion. */
    val selected: Set<String> = emptySet(),
    /** Photos that look alike instead of identical files. */
    val similar: Boolean = false,
    /** Share of the photos looked at. */
    val progress: Float = 0f
) {
    val selectedBytes: Long get() = sets.sumOf { set -> set.files.filter { it.path in selected }.sumOf { it.size } }
    val wastedBytes: Long get() = sets.sumOf { it.wastedBytes }
}

@HiltViewModel
class DuplicatesViewModel @Inject constructor(
    private val scanner: StorageScanner,
    private val operationManager: OperationManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(DuplicatesUiState())
    val uiState: StateFlow<DuplicatesUiState> = _uiState.asStateFlow()
    private var scanJob: Job? = null

    init {
        rescan()
        viewModelScope.launch {
            operationManager.results.collect { result ->
                val op = (result as? OperationResult.Success)?.operation
                if (op is FileOperation.Trash || op is FileOperation.Delete) rescan()
            }
        }
    }

    fun rescan() {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true, progress = 0f) }
            val similar = _uiState.value.similar
            val sets = if (similar) scanner.findSimilarPhotos { p -> _uiState.update { it.copy(progress = p) } } else scanner.findDuplicates()
            // Keep the oldest copy (first, sets are sorted by date); mark the rest. Which of several similar photos is best, only the user knows.
            val selected = if (similar) emptySet() else sets.flatMapTo(HashSet()) { set -> set.files.drop(1).map { it.path } }
            _uiState.update { DuplicatesUiState(isScanning = false, sets = sets, selected = selected, similar = similar) }
        }
    }

    fun setSimilar(similar: Boolean) {
        if (similar == _uiState.value.similar) return
        _uiState.update { DuplicatesUiState(similar = similar) }
        rescan()
    }

    /** Never lets every copy of a set be marked: one always survives. */
    fun toggle(set: DuplicateSet, path: String) = _uiState.update { s ->
        when {
            path in s.selected -> s.copy(selected = s.selected - path)
            set.files.count { it.path !in s.selected } <= 1 -> s
            else -> s.copy(selected = s.selected + path)
        }
    }

    fun delete(permanent: Boolean) {
        val paths = _uiState.value.selected.toList()
        if (paths.isNotEmpty()) operationManager.enqueue(if (permanent) FileOperation.Delete(paths) else FileOperation.Trash(paths))
    }
}
