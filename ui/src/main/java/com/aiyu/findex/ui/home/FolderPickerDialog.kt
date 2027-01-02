package com.aiyu.findex.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aiyu.findex.core.model.StorageDrive
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.ui.R
import java.io.File

/** Walks the device's folders to choose one. The system picker is no help here: it refuses Download and volume roots. */
@Composable
internal fun FolderPickerDialog(
    drives: List<StorageDrive>,
    folders: suspend (String) -> List<StorageItem>,
    onPick: (path: String, name: String) -> Unit,
    onDismiss: () -> Unit
) {
    // Null is the list of volumes, which a phone without a card skips.
    var path by rememberSaveable { mutableStateOf(drives.singleOrNull()?.path) }
    val drive = drives.firstOrNull { it.path == path }
    val name = path?.let { drive?.name ?: File(it).name }
    val items by produceState(emptyList<StorageItem>(), path) { value = path?.let { folders(it) }.orEmpty() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name ?: stringResource(R.string.home_add_folder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            // Each folder starts at the top, not where its parent was scrolled to.
            LazyColumn(Modifier.fillMaxWidth().height(360.dp), state = remember(path) { LazyListState() }) {
                if (path == null) items(drives, key = { it.path }) { FolderRow(it.name, Icons.Rounded.Folder) { path = it.path } }
                else {
                    if (drive == null || drives.size > 1) item(key = "up") {
                        FolderRow(stringResource(R.string.folder_up), Icons.Rounded.ArrowUpward) { path = if (drive != null) null else File(path!!).parent }
                    }
                    items(items, key = { it.path }) { FolderRow(it.name, Icons.Rounded.Folder) { path = it.path } }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(path!!, name!!) }, enabled = path != null) { Text(stringResource(R.string.home_add_this_folder)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun FolderRow(name: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clip(MaterialTheme.shapes.large).clickable(onClick = onClick)
    )
}
