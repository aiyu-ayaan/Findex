package com.aiyu.findex.ui.playback

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.ShapeIcon
import com.aiyu.findex.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the player holds, playing or paused. */
data class NowPlaying(val title: String, val artist: String?, val playing: Boolean)

/** Bar under the open screen while something is loaded in [PlaybackService]: back to the player, pause, or stop. */
@Composable
fun MiniPlayer(visible: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val now by PlaybackService.nowPlaying.collectAsStateWithLifecycle()
    // Kept while the bar slides away after closing.
    var last by remember { mutableStateOf(now) }
    if (now != null && now != last) last = now
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun send(command: (MediaController) -> Unit) { scope.launch { context.withPlayback(command) } }

    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    AnimatedVisibility(
        visible = visible && now != null,
        enter = expandVertically(spatial) + fadeIn(effects),
        exit = shrinkVertically(spatial) + fadeOut(effects),
        modifier = modifier
    ) {
        val item = last ?: return@AnimatedVisibility
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(horizontal = Dimens.md, vertical = Dimens.xs)
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.widthIn(max = Dimens.contentMaxWidth).fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                    modifier = Modifier
                        .clickable(onClickLabel = stringResource(R.string.viewer_audio_now_playing), onClick = onOpen)
                        .padding(horizontal = Dimens.sm, vertical = Dimens.xs)
                ) {
                    ShapeIcon(
                        icon = Icons.Rounded.MusicNote,
                        shape = MaterialShapes.Cookie9Sided,
                        container = MaterialTheme.colorScheme.secondary,
                        content = MaterialTheme.colorScheme.onSecondary,
                        size = 40.dp,
                        iconSize = 20.dp
                    )
                    Column(Modifier.weight(1f).padding(horizontal = Dimens.sm)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        item.artist?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    FilledIconButton(onClick = { send { if (item.playing) it.pause() else it.resume() } }) {
                        Icon(
                            if (item.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            stringResource(if (item.playing) R.string.viewer_audio_pause else R.string.viewer_audio_play)
                        )
                    }
                    IconButton(onClick = {
                        send {
                            it.pause() // saves the position
                            it.clearMediaItems() // takes the notification away
                        }
                    }) { Icon(Icons.Rounded.Close, stringResource(R.string.mini_player_close)) }
                }
            }
        }
    }
}

/** A failed or ended player needs `prepare` or a restart first. */
private fun Player.resume() {
    if (playbackState == Player.STATE_ENDED) seekToDefaultPosition()
    if (playbackState == Player.STATE_IDLE) prepare()
    play()
}

/** Connects for one [command] only, so a paused player is not kept alive by the bar. */
private suspend fun Context.withPlayback(command: (MediaController) -> Unit) {
    val controller = try {
        connectPlayback()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return // the service is gone, and with it the bar
    }
    command(controller)
    controller.release()
}
