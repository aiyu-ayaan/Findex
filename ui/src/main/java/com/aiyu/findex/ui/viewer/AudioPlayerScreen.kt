package com.aiyu.findex.ui.viewer

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.ShapeIcon
import com.aiyu.findex.ui.playlist.AddToPlaylistSheet
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.openFileWithChooser
import java.io.File

/** Full-screen now-playing page; the folder queue opens in a sheet. */
@Composable
fun AudioPlayerScreen(onBack: () -> Unit, viewModel: AudioPlayerViewModel = hiltViewModel()) {
    val s by viewModel.state.collectAsStateWithLifecycle()
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.viewer_audio_now_playing)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                actions = {
                    val context = LocalContext.current
                    IconButton(onClick = { showAdd = true }, enabled = s.current?.let(InAppViewers::isLocalAudio) == true) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, stringResource(R.string.playlist_add_to))
                    }
                    IconButton(onClick = { s.current?.let { context.openFileWithChooser(it) } }, enabled = s.current != null) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.action_open_in_another_app))
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            if (maxWidth > maxHeight) {
                Row(
                    Modifier.fillMaxSize().padding(Dimens.xl),
                    horizontalArrangement = Arrangement.spacedBy(Dimens.xl),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Artwork(s, Modifier.weight(1f).fillMaxSize())
                    NowPlayingControls(s, viewModel, onQueue = { showQueue = true }, modifier = Modifier.weight(1f))
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = Dimens.xl).padding(bottom = Dimens.xl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Artwork(s, Modifier.weight(1f).fillMaxWidth().padding(vertical = Dimens.lg))
                    NowPlayingControls(s, viewModel, onQueue = { showQueue = true })
                }
            }
        }
    }
    if (showAdd) s.current?.let { AddToPlaylistSheet(listOf(it), onDismiss = { showAdd = false }) }
    if (showQueue) QueueSheet(s, onPick = viewModel::playAt, onDismiss = { showQueue = false })
}

/** Square cover filling the space it is given; a music shape when the file has no art. */
@Composable
private fun Artwork(s: AudioUiState, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        AnimatedContent(s.art, label = "art") { art ->
            if (art != null) {
                Image(
                    art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(side).clip(MaterialTheme.shapes.extraLarge)
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(side).clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    ShapeIcon(
                        icon = Icons.Rounded.MusicNote,
                        shape = MaterialShapes.Cookie9Sided,
                        container = MaterialTheme.colorScheme.secondary,
                        content = MaterialTheme.colorScheme.onSecondary,
                        size = side * 0.45f,
                        iconSize = side * 0.2f
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingControls(s: AudioUiState, viewModel: AudioPlayerViewModel, onQueue: () -> Unit, modifier: Modifier = Modifier) {
    val file = s.current?.let(::File)
    Column(modifier.widthIn(max = 560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            s.title ?: file?.nameWithoutExtension.orEmpty(),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Text(
            s.artist ?: file?.parentFile?.name.orEmpty(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = Dimens.xs)
        )
        if (s.error) {
            Text(
                stringResource(R.string.viewer_audio_error), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = Dimens.sm)
            )
        }
        Slider(
            value = s.positionMs.toFloat(), onValueChange = { viewModel.seek(it.toInt()) },
            valueRange = 0f..s.durationMs.coerceAtLeast(1).toFloat(), enabled = s.durationMs > 0,
            modifier = Modifier.fillMaxWidth().padding(top = Dimens.lg)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(clock(s.positionMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(clock(s.durationMs), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(
            Modifier.fillMaxWidth().padding(top = Dimens.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            FilledTonalIconButton(onClick = viewModel::previous, modifier = Modifier.size(IconButtonDefaults.mediumContainerSize())) {
                Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.viewer_audio_previous))
            }
            FilledIconButton(
                onClick = viewModel::toggle,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(IconButtonDefaults.extraLargeContainerSize())
            ) {
                Icon(
                    if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (s.playing) R.string.viewer_audio_pause else R.string.viewer_audio_play),
                    Modifier.size(IconButtonDefaults.extraLargeIconSize)
                )
            }
            FilledTonalIconButton(onClick = viewModel::next, modifier = Modifier.size(IconButtonDefaults.mediumContainerSize())) {
                Icon(Icons.Rounded.SkipNext, stringResource(R.string.viewer_audio_next))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = Dimens.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FilledTonalIconToggleButton(checked = s.shuffle, onCheckedChange = { viewModel.toggleShuffle() }) {
                Icon(Icons.Rounded.Shuffle, stringResource(R.string.viewer_audio_shuffle))
            }
            IconButton(onClick = onQueue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.viewer_audio_queue)) }
            FilledTonalIconToggleButton(checked = s.repeat != RepeatMode.OFF, onCheckedChange = { viewModel.cycleRepeat() }) {
                Icon(if (s.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, stringResource(R.string.viewer_audio_repeat))
            }
        }
    }
}

@Composable
private fun QueueSheet(s: AudioUiState, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.viewer_audio_queue), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = Dimens.xl, vertical = Dimens.sm)
        )
        val list = rememberLazyListState()
        LaunchedEffect(Unit) { list.scrollToItem((s.index - 2).coerceAtLeast(0)) }
        LazyColumn(state = list, modifier = Modifier.navigationBarsPadding()) {
            itemsIndexed(s.queue) { i, path ->
                val playing = i == s.index
                ListItem(
                    headlineContent = { Text(File(path).nameWithoutExtension, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                    leadingContent = if (playing) {
                        { Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                    } else null,
                    colors = ListItemDefaults.colors(containerColor = if (playing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                    modifier = Modifier.clickable { onPick(i) }
                )
            }
            item { Spacer(Modifier.height(Dimens.lg)) }
        }
    }
}

internal fun clock(ms: Int): String =
    if (ms >= 3_600_000) "%d:%02d:%02d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60) else "%d:%02d".format(ms / 60_000, ms / 1000 % 60)
