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
import com.aiyu.findex.ui.navigation.LaunchRequests
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import java.io.File

/** The app's only player. Screens drive it through a `MediaController`, so playback outlives them; Media3 posts the media notification. */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {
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
        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .apply { playerIntent()?.let(::setSessionActivity) }
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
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

    private companion object {
        const val SKIP_MS = 10_000L
    }
}
