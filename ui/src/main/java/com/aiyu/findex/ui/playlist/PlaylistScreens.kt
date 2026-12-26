package com.aiyu.findex.ui.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aiyu.findex.core.repository.Playlist
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.FileThumbnail
import com.aiyu.findex.ui.components.readableGutter
import com.aiyu.findex.ui.explorer.NameDialog
import com.aiyu.findex.ui.theme.Dimens
import java.io.File

/** All playlists: open, create, rename, delete. */
@Composable
fun PlaylistsScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, viewModel: PlaylistsViewModel = hiltViewModel()) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Playlist?>(null) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.playlists_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.playlist_new)) },
                icon = { Icon(Icons.Rounded.Add, stringResource(R.string.playlist_new)) }, // the FAB hides its text from screen readers
                onClick = { creating = true }
            )
        }
    ) { padding ->
        if (playlists?.isEmpty() == true) EmptyHint(R.string.playlists_empty, Modifier.padding(padding))
        LazyColumn(contentPadding = listPadding(padding)) {
            items(playlists.orEmpty(), key = { it.id }) { playlist ->
                PlaylistRow(playlist, onClick = { onOpen(playlist.id) }) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_more_actions, playlist.name)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_rename)) },
                                leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                                onClick = { menu = false; renaming = playlist }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_delete)) },
                                leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                onClick = { menu = false; deleting = playlist }
                            )
                        }
                    }
                }
            }
        }
    }
    if (creating) NewPlaylistDialog(onConfirm = { viewModel.create(it); creating = false }, onDismiss = { creating = false })
    renaming?.let { p ->
        NameDialog(
            title = stringResource(R.string.action_rename), initial = p.name, confirmLabel = stringResource(R.string.action_rename),
            onConfirm = { viewModel.rename(p.id, it); renaming = null }, onDismiss = { renaming = null }
        )
    }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.playlist_delete_title, p.name)) },
            text = { Text(stringResource(R.string.playlist_delete_body)) },
            confirmButton = { TextButton(onClick = { viewModel.delete(p.id); deleting = null }) { Text(stringResource(R.string.action_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

/** Tracks of one playlist. [onPlay] gets the track to start with, null for the first. */
@Composable
fun PlaylistScreen(onBack: () -> Unit, onPlay: (playlistId: Long, path: String?) -> Unit, viewModel: PlaylistViewModel = hiltViewModel()) {
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val name by viewModel.name.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } }
            )
        },
        floatingActionButton = {
            if (tracks?.any { it.exists } == true) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.viewer_audio_play)) },
                    icon = { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.viewer_audio_play)) },
                    onClick = { onPlay(viewModel.id, null) }
                )
            }
        }
    ) { padding ->
        if (tracks?.isEmpty() == true) EmptyHint(R.string.playlist_empty, Modifier.padding(padding))
        LazyColumn(contentPadding = listPadding(padding)) {
            items(tracks.orEmpty(), key = { it.path }) { track ->
                val file = File(track.path)
                ListItem(
                    headlineContent = { Text(file.nameWithoutExtension, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                    supportingContent = {
                        Text(
                            if (track.exists) file.parentFile?.name.orEmpty() else stringResource(R.string.playlist_missing),
                            color = if (track.exists) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingContent = { FileThumbnail(track.path, false, file.extension) },
                    trailingContent = {
                        IconButton(onClick = { viewModel.remove(track.path) }) { Icon(Icons.Rounded.Close, stringResource(R.string.playlist_remove, file.nameWithoutExtension)) }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clip(MaterialTheme.shapes.large).clickable(enabled = track.exists) { onPlay(viewModel.id, track.path) }
                )
            }
        }
    }
}

/** Picks (or creates) the playlist that [paths] go to. */
@Composable
fun AddToPlaylistSheet(paths: List<String>, onDismiss: () -> Unit, viewModel: PlaylistsViewModel = hiltViewModel()) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.playlist_add_to), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = Dimens.xl, vertical = Dimens.sm)
        )
        LazyColumn(Modifier.navigationBarsPadding().padding(bottom = Dimens.lg)) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.playlist_new)) },
                    leadingContent = { Icon(Icons.Rounded.Add, null) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { creating = true }
                )
            }
            items(playlists.orEmpty(), key = { it.id }) { PlaylistRow(it, onClick = { viewModel.add(it.id, paths, onDismiss) }) }
        }
    }
    if (creating) NewPlaylistDialog(onConfirm = { viewModel.create(it, paths, onDismiss) }, onDismiss = { creating = false })
}

@Composable
private fun PlaylistRow(playlist: Playlist, onClick: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    ListItem(
        headlineContent = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(pluralStringResource(R.plurals.item_count, playlist.count, playlist.count)) },
        leadingContent = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick)
    )
}

@Composable
private fun NewPlaylistDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) = NameDialog(
    title = stringResource(R.string.playlist_new), initial = "", confirmLabel = stringResource(R.string.playlist_create),
    onConfirm = onConfirm, onDismiss = onDismiss
)

@Composable
private fun EmptyHint(textRes: Int, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(Dimens.xl), Alignment.Center) { Text(stringResource(textRes), color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** Leaves room for the floating button under the last row. */
@Composable
private fun listPadding(padding: PaddingValues) = PaddingValues(
    start = readableGutter(), end = readableGutter(), top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Dimens.xxl * 3
)
