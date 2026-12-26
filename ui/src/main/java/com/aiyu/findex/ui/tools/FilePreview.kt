package com.aiyu.findex.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.FileThumbnail
import com.aiyu.findex.ui.explorer.MediaViewerDialog
import com.aiyu.findex.ui.util.openFile
import com.aiyu.findex.ui.viewer.InAppViewers

/** Looking at a file before deciding to delete it. Call [Viewer] after the screen's own content: it covers it. */
class FilePreview(private val onOpen: (StorageItem) -> Unit) {
    internal var mediaPath by mutableStateOf<String?>(null)

    fun open(item: StorageItem) {
        if (InAppViewers.opensMedia(item.extension)) mediaPath = item.path else onOpen(item)
    }

    @Composable
    fun Viewer(items: List<StorageItem>) {
        mediaPath?.let { path -> MediaViewerDialog(items = items, initialPath = path, onDismiss = { mediaPath = null }) }
    }
}

/** [onRoute] navigates to a built-in viewer; other files open in another app. */
@Composable
fun rememberFilePreview(onRoute: (Any) -> Unit): FilePreview {
    val context = LocalContext.current
    return remember(context) { FilePreview { item -> InAppViewers.routeFor(item)?.let(onRoute) ?: context.openFile(item.path, item.size) } }
}

/** A file to keep or delete: the row previews it, the checkbox marks it. */
@Composable
fun PickFileRow(
    item: StorageItem,
    checked: Boolean,
    supporting: String,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    onOpenFolder: (() -> Unit)? = null
) {
    ListItem(
        headlineContent = { Text(item.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
        supportingContent = { Text(supporting, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
        leadingContent = { FileThumbnail(item.path, item.isDirectory, item.extension, lastModified = item.lastModified) },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onOpenFolder != null) {
                    IconButton(onClick = onOpenFolder) { Icon(Icons.Rounded.FolderOpen, stringResource(R.string.action_show_in_folder)) }
                }
                Checkbox(checked, onCheckedChange = { onToggle() }, modifier = Modifier.semantics { contentDescription = item.name })
            }
        },
        colors = ListItemDefaults.colors(
            containerColor = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        ),
        // A folder has nothing to preview here.
        modifier = modifier.clip(shape).clickable { if (item.isDirectory) onToggle() else onPreview() }
    )
}
