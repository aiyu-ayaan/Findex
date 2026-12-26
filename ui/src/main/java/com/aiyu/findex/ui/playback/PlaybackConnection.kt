package com.aiyu.findex.ui.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.ui.util.contentUriFor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Connects to [PlaybackService], starting it if needed. Main thread only; the caller releases the controller. */
suspend fun Context.connectPlayback(): MediaController {
    val future = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
    return suspendCancellableCoroutine { cont ->
        future.addListener({
            if (!cont.isActive) return@addListener
            runCatching { future.get() }.fold(cont::resume, cont::resumeWithException)
        }, ContextCompat.getMainExecutor(this))
        cont.invokeOnCancellation { MediaController.releaseFuture(future) }
    }
}

/** A playable item for a local or `smb://` [path]; the path is its media id. */
fun Context.playbackItem(path: String, size: Long = -1L): MediaItem {
    val uri = if (SmbPath.parse(path) != null) contentUriFor(path, size) else Uri.fromFile(File(path))
    return MediaItem.Builder()
        .setMediaId(path)
        .setUri(uri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .build()
}
