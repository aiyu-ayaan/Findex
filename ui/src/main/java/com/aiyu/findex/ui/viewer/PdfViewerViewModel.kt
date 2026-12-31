package com.aiyu.findex.ui.viewer

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.ui.navigation.PdfViewerRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal const val MAX_PDF_BITMAP_DIM = 4096
internal const val MAX_PDF_BITMAP_PIXELS = 8_000_000L
internal const val DEFAULT_PDF_RATIO = 1f
private const val MIN_PDF_RATIO = 0.05f
private const val MAX_PDF_RATIO = 20f

/** Computes bounded bitmap dimensions (width to height) for a PDF page so tall/banner pages cannot OOM or crash Canvas. */
internal fun boundedPdfBitmapSize(pageWidth: Int, pageHeight: Int, targetWidthPx: Int): Pair<Int, Int>? {
    if (pageWidth <= 0 || pageHeight <= 0 || targetWidthPx <= 0) return null
    var w = targetWidthPx.coerceAtMost(MAX_PDF_BITMAP_DIM).toDouble()
    var h = w * pageHeight.toDouble() / pageWidth.toDouble()
    if (!h.isFinite() || h <= 0.0) return null
    if (h > MAX_PDF_BITMAP_DIM) {
        val scale = MAX_PDF_BITMAP_DIM / h
        w *= scale
        h = MAX_PDF_BITMAP_DIM.toDouble()
    }
    val pixels = w * h
    if (pixels > MAX_PDF_BITMAP_PIXELS) {
        val scale = sqrt(MAX_PDF_BITMAP_PIXELS / pixels)
        w *= scale
        h *= scale
    }
    val outW = w.roundToInt().coerceIn(1, MAX_PDF_BITMAP_DIM)
    val outH = h.roundToInt().coerceIn(1, MAX_PDF_BITMAP_DIM)
    return outW to outH
}

/** Height/width ratio of a PDF page, guarding against 0/negative/non-finite dimensions. */
internal fun safePdfRatio(pageWidth: Int, pageHeight: Int): Float {
    if (pageWidth <= 0 || pageHeight <= 0) return DEFAULT_PDF_RATIO
    val r = pageHeight.toFloat() / pageWidth.toFloat()
    return if (r.isFinite() && r > 0f) r.coerceIn(MIN_PDF_RATIO, MAX_PDF_RATIO) else DEFAULT_PDF_RATIO
}

/** Width/height aspect ratio suitable for Compose `Modifier.aspectRatio(...)` (always finite and > 0). */
internal fun safePdfAspectRatio(heightOverWidth: Float): Float {
    if (!heightOverWidth.isFinite() || heightOverWidth <= 0f) return DEFAULT_PDF_RATIO
    val aspect = 1f / heightOverWidth
    return if (aspect.isFinite() && aspect > 0f) aspect else DEFAULT_PDF_RATIO
}

/** Page number shown in the PDF counter chip: `0` for empty 0-page documents, otherwise `1..pageCount`. */
internal fun pdfDisplayPage(firstVisibleItemIndex: Int, pageCount: Int): Int =
    if (pageCount <= 0) 0 else (firstVisibleItemIndex + 1).coerceIn(1, pageCount)

/**
 * Serializes access to a closeable PDF resource across IO coroutines and main-thread `onCleared()`,
 * ensuring `close()` never races with an in-flight render and always runs once the lock is free.
 */
internal class PdfResourceGuard<T>(
    private val cleanupScope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    private val onClose: (T) -> Unit
) {
    private val lock = Mutex()
    private val closed = AtomicBoolean(false)
    private var resource: T? = null

    val isClosed: Boolean get() = closed.get()

    suspend fun replace(open: () -> T?): T? = lock.withLock {
        closeLocked()
        if (closed.get()) return@withLock null
        val created = open()
        if (closed.get()) {
            created?.let { runCatching { onClose(it) } }
            return@withLock null
        }
        resource = created
        created
    }

    suspend fun <R> use(block: (T) -> R): R? = lock.withLock {
        if (closed.get()) return@withLock null
        val current = resource ?: return@withLock null
        block(current)
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        if (lock.tryLock()) {
            try {
                closeLocked()
            } finally {
                lock.unlock()
            }
        } else {
            cleanupScope.launch {
                lock.withLock { closeLocked() }
            }
        }
    }

    private fun closeLocked() {
        val current = resource ?: return
        resource = null
        runCatching { onClose(current) }
    }
}

sealed interface PdfState {
    data object Loading : PdfState
    data class Ready(val pages: Int) : PdfState
    /** [canTryPassword]: API 35+ can open protected files with a password; older devices can only hand off. */
    data class Protected(val canTryPassword: Boolean, val wrong: Boolean) : PdfState
    data object Failed : PdfState
}

@HiltViewModel
class PdfViewerViewModel @Inject constructor(savedStateHandle: SavedStateHandle) : ViewModel() {
    val route: PdfViewerRoute = savedStateHandle.toRoute<PdfViewerRoute>()

    private val _state = MutableStateFlow<PdfState>(PdfState.Loading)
    val state: StateFlow<PdfState> = _state.asStateFlow()

    private class OpenPdf(val fd: ParcelFileDescriptor, val renderer: PdfRenderer)
    private class CachedPage(val requestedWidthPx: Int, val bitmap: Bitmap)

    // PdfRenderer is not thread-safe and only one page may be open at a time.
    private val guard = PdfResourceGuard<OpenPdf> { openPdf ->
        runCatching { openPdf.renderer.close() }
        runCatching { openPdf.fd.close() }
    }
    private val cache = object : LruCache<Int, CachedPage>(6) {}

    init { open(null) }

    fun open(password: String?) {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                var result: PdfState = PdfState.Failed
                guard.replace {
                    cache.evictAll()
                    var pfd: ParcelFileDescriptor? = null
                    try {
                        pfd = ParcelFileDescriptor.open(File(route.path), ParcelFileDescriptor.MODE_READ_ONLY)
                        val r = if (Build.VERSION.SDK_INT >= 35 && password != null) {
                            PdfRenderer(pfd, LoadParams.Builder().setPassword(password).build())
                        } else PdfRenderer(pfd)
                        result = PdfState.Ready(r.pageCount)
                        OpenPdf(pfd, r)
                    } catch (e: CancellationException) {
                        runCatching { pfd?.close() }
                        throw e
                    } catch (e: SecurityException) {
                        runCatching { pfd?.close() }
                        result = PdfState.Protected(canTryPassword = Build.VERSION.SDK_INT >= 35, wrong = password != null)
                        null
                    } catch (e: Exception) {
                        runCatching { pfd?.close() }
                        result = PdfState.Failed
                        null
                    }
                }
                result
            }
        }
    }

    /** Page [index] scaled to [widthPx] (bounded to prevent OOM). Null if the renderer is gone or the page fails. */
    suspend fun page(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (widthPx <= 0 || guard.isClosed) return@withContext null
        cache.get(index)?.takeIf { it.requestedWidthPx == widthPx && !it.bitmap.isRecycled }?.let { return@withContext it.bitmap }
        try {
            guard.use { openPdf ->
                val r = openPdf.renderer
                if (index !in 0 until r.pageCount) return@use null
                r.openPage(index).use { p ->
                    val (bmpW, bmpH) = boundedPdfBitmapSize(p.width, p.height, widthPx) ?: return@use null
                    val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    cache.put(index, CachedPage(widthPx, bmp))
                    bmp
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Height/width ratio of page [index], so unrendered pages hold their space. */
    suspend fun ratio(index: Int): Float = withContext(Dispatchers.IO) {
        try {
            guard.use { openPdf ->
                val r = openPdf.renderer
                if (index !in 0 until r.pageCount) return@use DEFAULT_PDF_RATIO
                r.openPage(index).use { safePdfRatio(it.width, it.height) }
            } ?: DEFAULT_PDF_RATIO
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DEFAULT_PDF_RATIO
        }
    }

    override fun onCleared() {
        cache.evictAll()
        guard.close()
    }
}
