package com.aiyu.findex.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.navigation.toRoute
import com.aiyu.findex.core.repository.PlaylistRepository
import com.aiyu.findex.ui.navigation.AudioPlayerRoute
import com.aiyu.findex.ui.playback.connectPlayback
import com.aiyu.findex.ui.playback.playbackItem
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

enum class RepeatMode { OFF, ALL, ONE }

data class AudioUiState(
    val queue: List<String> = emptyList(),
    val index: Int = 0,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val repeat: RepeatMode = RepeatMode.OFF,
    val shuffle: Boolean = false,
    val error: Boolean = false,
    /** Tags of [current]; null until read, or when the file has none. */
    val title: String? = null,
    val artist: String? = null,
    val art: Bitmap? = null
) {
    val current: String? get() = queue.getOrNull(index)
}

/** Remote control of [com.aiyu.findex.ui.playback.PlaybackService]: playback goes on after the screen is gone. */
@HiltViewModel
class AudioPlayerViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val playlists: PlaylistRepository
) : ViewModel() {
    private val route: AudioPlayerRoute = savedStateHandle.toRoute<AudioPlayerRoute>()

    private val _state = MutableStateFlow(AudioUiState())
    val state: StateFlow<AudioUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player, queueChanged = events.contains(Player.EVENT_TIMELINE_CHANGED))
    }

    init {
        viewModelScope.launch {
            val c = try {
                context.connectPlayback()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = true) }
                return@launch
            }
            controller = c
            c.addListener(listener)
            open(c)
            sync(c, queueChanged = true)
            while (isActive) {
                if (c.isPlaying) _state.update { it.copy(positionMs = c.currentPosition.toInt()) }
                delay(300)
            }
        }
    }

    /** Plays what the route names. A track that is already playing goes on, also when only the queue around it changes. */
    private suspend fun open(c: MediaController) {
        if (route.path == null && route.playlistId == 0L) return // opened from the notification: show what is playing
        // Restored after a configuration or process change: the user may have moved on from the route's file.
        val opened = savedStateHandle.get<Boolean>(KEY_OPENED) == true
        savedStateHandle[KEY_OPENED] = true
        if (opened && c.mediaItemCount > 0) return
        val rawQueue = if (route.playlistId != 0L) playlists.tracks(route.playlistId).first().filter { it.exists }.map { it.path } else folderOf(route.path!!)
        val path = route.path ?: rawQueue.firstOrNull() ?: return
        val queue = windowQueue(rawQueue, path)
        val same = c.currentMediaItem?.mediaId == path && c.playerError == null
        if (!same || List(c.mediaItemCount) { c.getMediaItemAt(it).mediaId } != queue) {
            val start = if (same) c.currentPosition else C.TIME_UNSET // the service resumes it
            c.setPlaybackSpeed(1f) // a video may have changed it
            c.setMediaItems(queue.map { context.playbackItem(it) }, queue.indexOf(path).coerceAtLeast(0), start)
        }
        c.prepare()
        c.play()
    }

    private suspend fun folderOf(path: String): List<String> = withContext(Dispatchers.IO) {
        val all = File(path).parentFile?.listFiles { f -> f.isFile && f.extension.lowercase() in InAppViewers.AUDIO }
            ?.sortedWith(compareBy(com.aiyu.findex.core.model.NaturalOrder) { it.name })?.map { it.path }
            ?.takeIf { path in it } ?: return@withContext listOf(path)
        windowQueue(all, path)
    }

    private fun sync(p: Player, queueChanged: Boolean) {
        val before = _state.value
        val queue = if (queueChanged) List(p.mediaItemCount) { p.getMediaItemAt(it).mediaId } else before.queue
        val index = p.currentMediaItemIndex
        val moved = queue.getOrNull(index) != before.current
        _state.update {
            it.copy(
                queue = queue,
                index = index,
                playing = p.playWhenReady && (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING),
                positionMs = p.currentPosition.toInt(),
                durationMs = p.duration.takeIf { d -> d != C.TIME_UNSET }?.toInt() ?: 0,
                repeat = when (p.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    else -> RepeatMode.OFF
                },
                shuffle = p.shuffleModeEnabled,
                error = p.playerError != null,
                title = if (moved) null else it.title,
                artist = if (moved) null else it.artist,
                art = if (moved) null else it.art
            )
        }
        if (moved) queue.getOrNull(index)?.let(::loadTags)
    }

    private var tagJob: Job? = null

    private fun loadTags(path: String) {
        tagJob?.cancel()
        tagJob = viewModelScope.launch {
            val tags = withContext(Dispatchers.IO) { readTags(path) }
            _state.update { if (it.current == path) it.copy(title = tags.first, artist = tags.second, art = tags.third) else it }
        }
    }

    /** Title, artist and cover art, decoded near screen size (thumbnails are only 256 px). */
    private fun readTags(path: String): Triple<String?, String?, Bitmap?> = runCatching {
        MediaMetadataRetriever().run {
            try {
                setDataSource(path)
                val title = extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                val artist = (extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.takeIf { it.isNotBlank() }
                val art = embeddedPicture?.let { bytes ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= ART_PX) sample *= 2
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                }
                Triple(title, artist, art)
            } finally {
                runCatching { release() }
            }
        }
    }.getOrDefault(Triple(null, null, null))

    /** Runs [action] and starts playing; a failed or ended player needs `prepare` first. */
    private fun playAfter(action: (MediaController) -> Unit) {
        val c = controller ?: return
        action(c)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun toggle() {
        if (_state.value.playing) controller?.pause()
        else playAfter { if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition() }
    }

    fun next() = playAfter { if (it.hasNextMediaItem()) it.seekToNextMediaItem() else it.seekToDefaultPosition(0) }

    /** Restarts the track when more than 3 s in, like most players. */
    fun previous() = playAfter { it.seekToPrevious() }
    fun playAt(index: Int) = playAfter { it.seekToDefaultPosition(index) }

    fun seek(ms: Int) {
        controller?.seekTo(ms.toLong())
        _state.update { it.copy(positionMs = ms) }
    }

    fun cycleRepeat() {
        controller?.repeatMode = when (_state.value.repeat) {
            RepeatMode.OFF -> Player.REPEAT_MODE_ALL
            RepeatMode.ALL -> Player.REPEAT_MODE_ONE
            RepeatMode.ONE -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    override fun onCleared() {
        controller?.run {
            removeListener(listener)
            release()
        }
    }

    private companion object {
        const val ART_PX = 1024
        const val KEY_OPENED = "opened"
    }
}

internal const val MAX_AUDIO_QUEUE_ITEMS = 200

/**
 * Keeps at most [maxItems] tracks centered around [targetPath] so a single Binder IPC
 * `setMediaItems` transaction never throws `TransactionTooLargeException` on huge folders.
 */
internal fun windowQueue(
    allPaths: List<String>,
    targetPath: String?,
    maxItems: Int = MAX_AUDIO_QUEUE_ITEMS
): List<String> {
    if (maxItems <= 0) return emptyList()
    if (allPaths.size <= maxItems) return allPaths
    val idx = if (targetPath != null) allPaths.indexOf(targetPath) else 0
    if (idx < 0) return allPaths.take(maxItems)
    val half = maxItems / 2
    var start = (idx - half).coerceAtLeast(0)
    val end = (start + maxItems).coerceAtMost(allPaths.size)
    start = (end - maxItems).coerceAtLeast(0)
    return allPaths.subList(start, end)
}
