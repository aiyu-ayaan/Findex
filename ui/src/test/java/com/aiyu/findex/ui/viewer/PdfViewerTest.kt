package com.aiyu.findex.ui.viewer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class PdfViewerTest {
    @Test fun bitmapSizePreservesStandardPagesAndCapsBanners() {
        val a4 = boundedPdfBitmapSize(pageWidth = 612, pageHeight = 792, targetWidthPx = 1080)
        assertNotNull(a4)
        assertEquals(1080, a4!!.first)
        assertEquals(1398, a4.second)
        assertTrue(a4.first.toLong() * a4.second.toLong() <= MAX_PDF_BITMAP_PIXELS)

        // Tall 1:1000 banner must be bounded by both max dim and pixel budget.
        val tall = boundedPdfBitmapSize(pageWidth = 100, pageHeight = 100_000, targetWidthPx = 1440)
        assertNotNull(tall)
        assertTrue(tall!!.first in 1..MAX_PDF_BITMAP_DIM)
        assertTrue(tall.second in 1..MAX_PDF_BITMAP_DIM)
        assertTrue(tall.first.toLong() * tall.second.toLong() <= MAX_PDF_BITMAP_PIXELS)

        // Huge square page must be scaled within pixel budget.
        val huge = boundedPdfBitmapSize(pageWidth = 8000, pageHeight = 8000, targetWidthPx = 5000)
        assertNotNull(huge)
        assertTrue(huge!!.first in 1..MAX_PDF_BITMAP_DIM)
        assertTrue(huge.second in 1..MAX_PDF_BITMAP_DIM)
        assertTrue(huge.first.toLong() * huge.second.toLong() <= MAX_PDF_BITMAP_PIXELS)
    }

    @Test fun bitmapSizeRejectsNonPositiveDimensions() {
        assertNull(boundedPdfBitmapSize(0, 100, 1080))
        assertNull(boundedPdfBitmapSize(100, 0, 1080))
        assertNull(boundedPdfBitmapSize(-10, 100, 1080))
        assertNull(boundedPdfBitmapSize(100, -10, 1080))
        assertNull(boundedPdfBitmapSize(100, 100, 0))
        assertNull(boundedPdfBitmapSize(100, 100, -5))
    }

    @Test fun ratioAndAspectRatioGuardInvalidDimensions() {
        assertEquals(DEFAULT_PDF_RATIO, safePdfRatio(0, 100), 0.0001f)
        assertEquals(DEFAULT_PDF_RATIO, safePdfRatio(100, 0), 0.0001f)
        assertEquals(DEFAULT_PDF_RATIO, safePdfRatio(-1, 50), 0.0001f)
        assertEquals(DEFAULT_PDF_RATIO, safePdfRatio(50, -1), 0.0001f)
        assertEquals(792f / 612f, safePdfRatio(612, 792), 0.001f)

        for (bad in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            val aspect = safePdfAspectRatio(bad)
            assertTrue("aspect must be finite and > 0 for $bad", aspect.isFinite() && aspect > 0f)
        }
        assertEquals(612f / 792f, safePdfAspectRatio(792f / 612f), 0.001f)
    }

    @Test fun displayPageHandlesZeroPagePdfCleanly() {
        assertEquals(0, pdfDisplayPage(firstVisibleItemIndex = 0, pageCount = 0))
        assertEquals(0, pdfDisplayPage(firstVisibleItemIndex = 3, pageCount = 0))
        assertEquals(1, pdfDisplayPage(firstVisibleItemIndex = 0, pageCount = 5))
        assertEquals(3, pdfDisplayPage(firstVisibleItemIndex = 2, pageCount = 5))
        assertEquals(5, pdfDisplayPage(firstVisibleItemIndex = 99, pageCount = 5))
    }

    @Test fun resourceGuardWaitsForInFlightRenderBeforeClosing() = runBlocking {
        val closedLatch = CountDownLatch(1)
        val closeCount = AtomicInteger(0)
        val closedDuringRender = AtomicBoolean(false)
        val renderStarted = CompletableDeferred<Unit>()
        val allowRenderFinish = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val guard = PdfResourceGuard<AtomicBoolean>(cleanupScope = scope) { closedFlag ->
            closedFlag.set(true)
            closeCount.incrementAndGet()
            closedLatch.countDown()
        }

        val resource = AtomicBoolean(false)
        assertNotNull(guard.replace { resource })

        val renderJob = async(Dispatchers.IO) {
            guard.use { flag ->
                renderStarted.complete(Unit)
                runBlocking { allowRenderFinish.await() }
                // Must still be open while inside lock!
                closedDuringRender.set(flag.get())
                "rendered"
            }
        }

        renderStarted.await()
        // Trigger close while render holds the lock (mirrors onCleared() on main thread).
        guard.close()
        assertFalse("Resource must not close while render is active", resource.get())

        allowRenderFinish.complete(Unit)
        assertEquals("rendered", renderJob.await())
        assertFalse("Resource was closed mid-render", closedDuringRender.get())
        assertTrue("Resource must close after in-flight render exits", closedLatch.await(2, TimeUnit.SECONDS))
        assertEquals(1, closeCount.get())
        assertTrue(resource.get())
        assertNull("Subsequent renders after close must return null", guard.use { "should-not-run" })
    }

    @Test fun resourceGuardClosesImmediatelyWhenIdle() = runBlocking {
        val closeCount = AtomicInteger(0)
        val guard = PdfResourceGuard<String> { closeCount.incrementAndGet() }
        guard.replace { "doc" }
        guard.close()
        assertEquals(1, closeCount.get())
        assertNull(guard.use { it })
        // Double close is a no-op.
        guard.close()
        assertEquals(1, closeCount.get())
    }
}
