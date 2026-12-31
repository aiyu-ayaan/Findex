package com.aiyu.findex.ui.viewer

import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.isShortWindow
import com.aiyu.findex.ui.playback.connectPlayback
import com.aiyu.findex.ui.playback.playbackItem
import com.aiyu.findex.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/**
 * Plays [item] in [com.aiyu.findex.ui.playback.PlaybackService] and shows its picture here. Leaving the screen or the
 * app stops it, unless the user switched on background playback: then the sound goes on under the media notification.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    item: StorageItem,
    showControls: Boolean,
    /** Height covered by the viewer's own bottom bar; the controls sit above it. */
    bottomInset: Dp,
    onEnded: () -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var background by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(true) }
    val currentOnEnded by rememberUpdatedState(onEnded)
    val currentOnError by rememberUpdatedState(onError)

    LaunchedEffect(item.path) {
        try {
            controller = context.connectPlayback()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentOnError()
        }
    }
    val c = controller
    DisposableEffect(c) {
        if (c == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (!player.plays(item)) return
                playing = player.playWhenReady
                buffering = player.playbackState == Player.STATE_BUFFERING
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) currentOnEnded()
            }

            override fun onPlayerError(error: PlaybackException) = currentOnError()
        }
        c.addListener(listener)
        c.shuffleModeEnabled = false
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.setPlaybackSpeed(1f)
        c.setMediaItem(context.playbackItem(item.path, item.size))
        c.prepare()
        c.play()
        onDispose {
            c.removeListener(listener)
            if (!background && c.plays(item)) {
                c.pause() // saves the position
                c.clearMediaItems() // takes the notification away
            }
            c.release()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!background) controller?.takeIf { it.plays(item) }?.pause() }

    Box(modifier.fillMaxSize().then(if (playing) Modifier.keepScreenOn() else Modifier), contentAlignment = Alignment.Center) {
        // TextureView: the viewer scales and slides this page, which a SurfaceView does not follow.
        ContentFrame(c, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
        if (buffering) LoadingIndicator()
        if (c != null) {
            val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            AnimatedVisibility(showControls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(effects), exit = fadeOut(effects)) {
                VideoControls(c, playing, background, onBackground = { background = it }, Modifier.padding(bottom = bottomInset))
            }
        }
    }
}

@Composable
private fun VideoControls(c: MediaController, playing: Boolean, background: Boolean, onBackground: (Boolean) -> Unit, modifier: Modifier) {
    var position by remember { mutableStateOf(0L) }
    var duration by remember { mutableStateOf(0L) }
    var dragged by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableStateOf(c.playbackParameters.speed) }
    LaunchedEffect(c) {
        while (true) {
            position = c.currentPosition
            duration = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            delay(300)
        }
    }
    val seekBar: @Composable (Modifier) -> Unit = { m ->
        val seekLabel = stringResource(R.string.video_seek)
        // Seeks on release: every seek on a network share is a new read.
        Slider(
            value = dragged ?: position.toFloat(),
            onValueChange = { dragged = it },
            onValueChangeFinished = { dragged?.let { position = it.toLong(); c.seekTo(position) }; dragged = null },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
            enabled = duration > 0,
            modifier = m.semantics { contentDescription = seekLabel }
        )
    }
    val elapsed: @Composable () -> Unit = { Text(clock((dragged?.toLong() ?: position).toInt()), style = MaterialTheme.typography.labelMedium) }
    val total: @Composable () -> Unit = { Text(clock(duration.toInt()), style = MaterialTheme.typography.labelMedium) }
    val speedButton: @Composable () -> Unit = {
        Box {
            var menu by remember { mutableStateOf(false) }
            val label = stringResource(R.string.video_speed)
            TextButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "$label ${speedLabel(speed)}" }) { Text(speedLabel(speed)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
                SPEEDS.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(speedLabel(s), color = if (s == speed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                        onClick = { menu = false; speed = s; c.setPlaybackSpeed(s) }
                    )
                }
            }
        }
    }
    val transport: @Composable (Dp) -> Unit = { playSize ->
        FilledTonalIconButton(onClick = c::seekBack) { Icon(Icons.Rounded.Replay10, stringResource(R.string.video_back_10)) }
        FilledIconButton(onClick = { if (playing) c.pause() else c.play() }, modifier = Modifier.size(playSize)) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.action_pause else R.string.action_play))
        }
        FilledTonalIconButton(onClick = c::seekForward) { Icon(Icons.Rounded.Forward10, stringResource(R.string.video_forward_10)) }
    }
    val backgroundButton: @Composable () -> Unit = {
        FilledTonalIconToggleButton(checked = background, onCheckedChange = onBackground) {
            Icon(Icons.Rounded.Headphones, stringResource(R.string.video_background))
        }
    }
    val short = isShortWindow()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        shape = MaterialTheme.shapes.extraLarge,
        modifier = if (short) modifier.safeDrawingPadding().padding(horizontal = Dimens.md, vertical = Dimens.xs)
        else modifier.padding(Dimens.md).widthIn(max = 560.dp)
    ) {
        if (short) {
            // One row, so a phone in landscape keeps its picture.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Dimens.sm),
                horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                transport(Dimens.minTouch)
                Spacer(Modifier.width(Dimens.xs))
                elapsed()
                seekBar(Modifier.weight(1f))
                total()
                speedButton()
                backgroundButton()
            }
        } else {
            Column(Modifier.padding(horizontal = Dimens.lg, vertical = Dimens.sm)) {
                seekBar(Modifier)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    elapsed()
                    total()
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    speedButton()
                    transport(56.dp)
                    backgroundButton()
                }
            }
        }
    }
}

/** False once something else, such as a song, took over the shared player: then it is not ours to stop. */
private fun Player.plays(item: StorageItem) = currentMediaItem?.mediaId == item.path

private fun speedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"
