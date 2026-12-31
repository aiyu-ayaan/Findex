package com.aiyu.findex.ui.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aiyu.findex.core.repository.PlaybackRepository
import com.aiyu.findex.ui.components.isVideoExtension
import com.aiyu.findex.ui.navigation.LaunchRequests
import com.aiyu.findex.ui.viewer.InAppViewers
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/** The app's only player. Screens drive it through a `MediaController`, so playback outlives them; Media3 posts the media notification. */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {
    @Inject lateinit var positions: PlaybackRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(SKIP_MS)
            .setSeekForwardIncrementMs(SKIP_MS)
            .build()
        player.addListener(TitleFallback(player))
        player.addListener(PositionSaver(player))
        player.addListener(NowPlayingPublisher)
        scope.launch {
            while (isActive) {
                delay(SAVE_EVERY_MS)
                if (player.isPlaying) save(player)
            }
        }
        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .apply { playerIntent()?.let(::setSessionActivity) }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        scope.cancel() // at most SAVE_EVERY_MS of progress is lost
        session?.run {
            player.release()
            release()
        }
        session = null
        _nowPlaying.value = null
        _activeMedia.value = null
        super.onDestroy()
    }

    /** Tapping the notification opens the now-playing page. */
    private fun playerIntent(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
        PendingIntent.getActivity(
            this, 0,
            Intent(launch)
                .setAction(LaunchRequests.ACTION_OPEN_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private inner class Callback : MediaSession.Callback {
        /** URIs do not survive the trip through the session; they travel in the request metadata. Only this app may set them. */
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> = Futures.immediateFuture(
            if (controller.packageName != packageName) emptyList()
            else mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }
        )

        /** Without a start position the file resumes where it was left. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val index = startIndex.coerceAtLeast(0) // INDEX_UNSET for a single file; Media3 then ignores the position
            val resume = mediaItems.getOrNull(index)?.takeIf { startPositionMs == C.TIME_UNSET }
                ?: return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            // If reopening the same item already playing in background (e.g. video from MiniPlayer), keep its live position.
            val currentPlayer = mediaSession.player
            if (currentPlayer.currentMediaItem?.mediaId == resume.mediaId &&
                currentPlayer.playerError == null &&
                currentPlayer.playbackState != Player.STATE_ENDED
            ) {
                return super.onSetMediaItems(mediaSession, controller, mediaItems, index, currentPlayer.currentPosition)
            }
            return scope.futureFrom {
                val start = positions.startPosition(resume.mediaId)
                super@Callback.onSetMediaItems(mediaSession, controller, mediaItems, index, start)
            }
        }
    }

    /** Names untagged files after the file; set only after reading, because item metadata would hide the file's own tags. */
    private class TitleFallback(private val player: Player) : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            val item = player.currentMediaItem ?: return
            if (tracks.isEmpty || !player.mediaMetadata.title.isNullOrBlank()) return
            val title = File(item.mediaId).nameWithoutExtension
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setTitle(title).build()).build()
            )
        }
    }

    private fun save(player: Player) {
        val path = player.currentMediaItem?.mediaId ?: return
        save(path, player.currentPosition, player.duration)
    }

    private fun save(path: String, positionMs: Long, durationMs: Long) {
        scope.launch { positions.save(path, positionMs, durationMs) }
    }

    /** Saves where a file is left: on pause, at its end, and when another file takes over. */
    private inner class PositionSaver(private val player: Player) : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying && player.playbackState != Player.STATE_IDLE) save(player)
        }

        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            val left = old.mediaItem?.mediaId ?: return
            if (left == new.mediaItem?.mediaId) return
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) save(left, 0, 0) // played to the end
            else save(left, old.positionMs, C.TIME_UNSET)
        }
    }

    private object NowPlayingPublisher : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val item = player.currentMediaItem
            _nowPlaying.value = item?.let {
                NowPlaying(
                    title = player.mediaMetadata.title?.toString()?.ifBlank { null } ?: File(it.mediaId).nameWithoutExtension,
                    artist = player.mediaMetadata.artist?.toString()?.ifBlank { null },
                    playing = player.playWhenReady && (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
                )
            }
            _activeMedia.value = item?.let {
                val mimeType = it.localConfiguration?.mimeType
                val hasVideoTrack = player.currentTracks.containsType(C.TRACK_TYPE_VIDEO)
                val size = it.localConfiguration?.uri?.getQueryParameter("size")?.toLongOrNull() ?: -1L
                ActiveMedia(
                    path = it.mediaId,
                    isVideo = isVideoMedia(it.mediaId, mimeType, hasVideoTrack),
                    size = size
                )
            }
        }
    }

    /** Metadata of the item loaded in [PlaybackService], used to route MiniPlayer/notification taps to the right viewer. */
    data class ActiveMedia(val path: String, val isVideo: Boolean, val size: Long = -1L)

    companion object {
        private const val SAVE_EVERY_MS = 5_000L
        private const val SKIP_MS = 10_000L

        private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
        private val _activeMedia = MutableStateFlow<ActiveMedia?>(null)

        /** Null while nothing is loaded. Readable without connecting, which would start the service. */
        val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

        /** Path and media type of the currently loaded item, or null while idle. */
        val activeMedia: StateFlow<ActiveMedia?> = _activeMedia.asStateFlow()
    }
}

/**
 * Bridges a suspending [ListenableFuture] producer into a [SettableFuture] that is guaranteed
 * to complete with an exception or cancellation even if [block] throws or the scope is cancelled.
 */
internal fun <T> CoroutineScope.futureFrom(block: suspend () -> ListenableFuture<T>): SettableFuture<T> {
    val result = SettableFuture.create<T>()
    if (!isActive) {
        result.cancel(false)
        return result
    }
    var delegated = false
    val job = launch {
        try {
            val inner = block()
            delegated = true
            result.setFuture(inner)
        } catch (e: CancellationException) {
            result.cancel(false)
            throw e
        } catch (t: Throwable) {
            result.setException(t)
        }
    }
    job.invokeOnCompletion { cause ->
        if (!delegated && !result.isDone) {
            when (cause) {
                null, is CancellationException -> result.cancel(false)
                else -> result.setException(cause)
            }
        }
    }
    return result
}

/** Determines whether a loaded media item represents a video rather than audio-only playback. */
internal fun isVideoMedia(mediaId: String, mimeType: String?, hasVideoTrack: Boolean): Boolean {
    if (mimeType?.startsWith("video/", ignoreCase = true) == true) return true
    val ext = mediaId.substringAfterLast('/').substringAfterLast('.', "").lowercase()
    if (isVideoExtension(ext)) return true
    if (ext in InAppViewers.AUDIO) return false
    return hasVideoTrack
}
