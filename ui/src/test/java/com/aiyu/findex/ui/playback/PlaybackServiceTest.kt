package com.aiyu.findex.ui.playback

import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class PlaybackServiceTest {
    @Test fun futureFromCompletesOnSuccess() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val future = scope.futureFrom { Futures.immediateFuture("ok") }
        assertTrue(future.isDone)
        assertEquals("ok", future.get(1, TimeUnit.SECONDS))
    }

    @Test fun futureFromCompletesWithExceptionWhenBlockThrows() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val future = scope.futureFrom<String> { throw IllegalStateException("db failure") }
        assertTrue(future.isDone)
        val ex = assertThrows(ExecutionException::class.java) { future.get(1, TimeUnit.SECONDS) }
        assertTrue(ex.cause is IllegalStateException)
        assertEquals("db failure", ex.cause?.message)
    }

    @Test fun futureFromCancelsWhenScopeCancelledInFlight() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val started = CompletableDeferred<Unit>()
        val never = CompletableDeferred<Unit>()
        val future = scope.futureFrom<String> {
            started.complete(Unit)
            never.await()
            Futures.immediateFuture("unreachable")
        }
        kotlinx.coroutines.runBlocking { started.await() }
        scope.cancel()
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            future.get(2, TimeUnit.SECONDS)
        }
        assertTrue(future.isDone)
        assertTrue(future.isCancelled)
    }

    @Test fun futureFromCancelsImmediatelyOnAlreadyCancelledScope() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.cancel()
        val future = scope.futureFrom { Futures.immediateFuture("never") }
        assertTrue(future.isDone)
        assertTrue(future.isCancelled)
    }

    @Test fun futureFromPreservesAsyncInnerFutureWithoutPrematureCancel() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val inner = SettableFuture.create<String>()
        val outer = scope.futureFrom { inner }
        assertFalse("Outer future must stay pending until inner async future completes", outer.isDone)
        inner.set("delayed")
        assertTrue(outer.isDone)
        assertEquals("delayed", outer.get(1, TimeUnit.SECONDS))
    }

    @Test fun isVideoMediaDistinguishesVideoFromAudio() {
        assertTrue(isVideoMedia("/sdcard/Movies/clip.mp4", mimeType = null, hasVideoTrack = false))
        assertTrue(isVideoMedia("/sdcard/Movies/clip.mkv", mimeType = null, hasVideoTrack = false))
        assertTrue(isVideoMedia("smb://1/share/movie.WEBM", mimeType = null, hasVideoTrack = false))
        assertTrue(isVideoMedia("/sdcard/unknown", mimeType = "video/mp4", hasVideoTrack = false))
        assertTrue(isVideoMedia("/sdcard/stream", mimeType = null, hasVideoTrack = true))

        assertFalse(isVideoMedia("/sdcard/Music/song.mp3", mimeType = null, hasVideoTrack = false))
        assertFalse(isVideoMedia("/sdcard/Music/song.mp3", mimeType = "audio/mpeg", hasVideoTrack = true))
        assertFalse(isVideoMedia("/sdcard/Music/track.flac", mimeType = null, hasVideoTrack = true))
        assertFalse(isVideoMedia("/sdcard/Music/voice.opus", mimeType = null, hasVideoTrack = false))
    }
}
