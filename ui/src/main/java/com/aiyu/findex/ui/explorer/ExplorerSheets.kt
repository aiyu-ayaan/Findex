package com.aiyu.findex.ui.explorer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.animation.AnimatedVisibility
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.ui.components.titleRes
import com.aiyu.findex.core.model.SortBy
import com.aiyu.findex.core.model.SortSpec
import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.ui.LocalDeletePermanently
import com.aiyu.findex.ui.LocalOpenSettings
import com.aiyu.findex.ui.R
import androidx.compose.ui.text.style.TextDecoration
import com.aiyu.findex.ui.components.FileThumbnail
import com.aiyu.findex.ui.components.groupedShape
import com.aiyu.findex.ui.components.isImageExtension
import com.aiyu.findex.ui.shortcuts.canPinShortcuts
import androidx.compose.ui.platform.LocalContext
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.formatDate
import com.aiyu.findex.ui.util.formatSize
import com.aiyu.findex.ui.viewer.isLocalAudio

enum class ItemAction { OPEN, OPEN_WITH, OPEN_IN_NEW_TAB, SHARE, SHOW_IN_FOLDER, RESTORE, COPY, CUT, RENAME, COMPRESS, EXTRACT, BOOKMARK, DETAILS, DELETE, TAGS, PIN_SHORTCUT, MOVE_TO_VAULT, COMPRESS_IMAGE, BATCH_RENAME, BACK_UP, ADD_TO_PLAYLIST }

val ExplorerItemActions = ItemAction.entries.toSet() - ItemAction.SHOW_IN_FOLDER - ItemAction.RESTORE

/** On an SMB share: no archives (they need local files), no recycle bin restore, no vault or image tools. */
val NetworkItemActions = ExplorerItemActions - ItemAction.COMPRESS - ItemAction.EXTRACT - ItemAction.MOVE_TO_VAULT - ItemAction.COMPRESS_IMAGE - ItemAction.BACK_UP - ItemAction.ADD_TO_PLAYLIST

/** Long-press-free per-item actions, opened from the row's overflow button. */
@Composable
fun ItemActionSheet(
    item: StorageItem,
    onAction: (ItemAction) -> Unit,
    onDismiss: () -> Unit,
    allowed: Set<ItemAction> = ExplorerItemActions
) {
    val canPin = item.isDirectory && LocalContext.current.canPinShortcuts()

    // Frequent actions get the button row; short menus (recycle bin, search, archive) stay a plain list.
    val frequent = listOfNotNull(
        SheetAction(ItemAction.COPY, Icons.Rounded.ContentCopy, R.string.action_copy),
        SheetAction(ItemAction.CUT, Icons.Rounded.ContentCut, R.string.action_cut),
        SheetAction(ItemAction.RENAME, Icons.Rounded.DriveFileRenameOutline, R.string.action_rename),
        SheetAction(ItemAction.SHARE, Icons.Rounded.Share, R.string.action_share).takeIf { !item.isDirectory }
    ).filter { it.action in allowed }
    val quick = if (frequent.size > 1) frequent else emptyList()

    val opening = buildList {
        if (item.isArchive) add(SheetAction(ItemAction.OPEN, Icons.Rounded.FolderZip, R.string.action_browse))
        else if (!item.isDirectory) {
            add(SheetAction(ItemAction.OPEN, Icons.AutoMirrored.Rounded.OpenInNew, R.string.action_open))
            add(SheetAction(ItemAction.OPEN_WITH, Icons.AutoMirrored.Rounded.OpenInNew, R.string.action_open_in_another_app))
        }
        if (item.isDirectory) add(SheetAction(ItemAction.OPEN_IN_NEW_TAB, Icons.Rounded.Tab, R.string.action_open_in_new_tab))
        if (quick.isEmpty()) addAll(frequent)
        add(SheetAction(ItemAction.SHOW_IN_FOLDER, Icons.Rounded.FolderOpen, R.string.action_show_in_folder))
        add(SheetAction(ItemAction.RESTORE, Icons.Rounded.RestoreFromTrash, R.string.action_restore))
    }.filter { it.action in allowed }

    val tools = buildList {
        if (item.isArchive) add(SheetAction(ItemAction.EXTRACT, Icons.Rounded.Unarchive, R.string.action_extract))
        else add(SheetAction(ItemAction.COMPRESS, Icons.Rounded.FolderZip, R.string.action_compress))
        if (!item.isDirectory && isImageExtension(item.extension)) add(SheetAction(ItemAction.COMPRESS_IMAGE, Icons.Rounded.PhotoSizeSelectLarge, R.string.action_compress_image))
        add(SheetAction(ItemAction.BOOKMARK, Icons.Rounded.BookmarkBorder, R.string.action_bookmark))
        add(SheetAction(ItemAction.TAGS, Icons.AutoMirrored.Rounded.Label, R.string.action_tags))
        if (item.isDirectory) add(SheetAction(ItemAction.BACK_UP, Icons.Rounded.Backup, R.string.action_back_up))
        if (canPin) add(SheetAction(ItemAction.PIN_SHORTCUT, Icons.Rounded.PushPin, R.string.action_pin_shortcut))
        if (item.isLocalAudio) add(SheetAction(ItemAction.ADD_TO_PLAYLIST, Icons.AutoMirrored.Rounded.PlaylistAdd, R.string.playlist_add_to))
        add(SheetAction(ItemAction.MOVE_TO_VAULT, Icons.Rounded.Lock, R.string.action_move_to_vault))
    }.filter { it.action in allowed }

    // Always opens fully: dragging from half to full left the rows unclickable.
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Dimens.md),
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Dimens.gutter)
                .padding(bottom = Dimens.lg)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileThumbnail(item.path, item.isDirectory, item.extension, size = 52.dp, lastModified = item.lastModified)
                Column(Modifier.weight(1f).padding(horizontal = Dimens.lg)) {
                    Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (item.isDirectory) formatDate(item.lastModified) else formatSize(item.size) + " · " + formatDate(item.lastModified),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (ItemAction.DETAILS in allowed) {
                    IconButton(onClick = { onAction(ItemAction.DETAILS) }) {
                        Icon(Icons.Rounded.Info, contentDescription = stringResource(R.string.action_details))
                    }
                }
            }
            if (quick.isNotEmpty()) QuickActions(quick, onAction)
            ActionGroup(opening, onAction)
            ActionGroup(tools, onAction)
            // Destructive action separated and in the error color.
            if (ItemAction.DELETE in allowed) {
                Surface(
                    onClick = { onAction(ItemAction.DELETE) },
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Dimens.sm, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.heightIn(min = Dimens.minTouch).padding(Dimens.md)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Text(stringResource(R.string.action_delete), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

private data class SheetAction(val action: ItemAction, val icon: ImageVector, val labelRes: Int)

/** Equal-width tonal buttons for the most frequent actions. */
@Composable
private fun QuickActions(actions: List<SheetAction>, onAction: (ItemAction) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max)
    ) {
        actions.forEach { entry ->
            Surface(
                onClick = { onAction(entry.action) },
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Dimens.xs),
                    modifier = Modifier.padding(horizontal = Dimens.xs, vertical = Dimens.md)
                ) {
                    Icon(entry.icon, contentDescription = null)
                    Text(stringResource(entry.labelRes), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

/** A grouped list, shaped like the file rows. Draws nothing when empty. */
@Composable
private fun ActionGroup(actions: List<SheetAction>, onAction: (ItemAction) -> Unit) {
    if (actions.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.xxs)) {
        actions.forEachIndexed { index, entry ->
            Surface(
                onClick = { onAction(entry.action) },
                shape = groupedShape(index, actions.size),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.heightIn(min = Dimens.minTouch).padding(horizontal = Dimens.lg, vertical = Dimens.md)
                ) {
                    Icon(entry.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(Dimens.lg))
                    Text(stringResource(entry.labelRes), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
internal fun ActionRow(icon: ImageVector, labelRes: Int, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(labelRes), color = tint) },
        leadingContent = { Icon(icon, contentDescription = null, tint = tint) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .padding(horizontal = Dimens.sm)
            .clip(MaterialTheme.shapes.large)
            .selectable(selected = false, role = Role.Button, onClick = onClick)
    )
}

/** Sort field + direction, and view options. */
@Composable
fun SortSheet(
    sort: SortSpec,
    onSort: (SortSpec) -> Unit,
    filter: FileFilter,
    onFilter: (FileFilter) -> Unit,
    /** Offered under "Extension"; see [commonExtensions]. */
    extensions: List<String>,
    onDismiss: () -> Unit,
    /** Off where every file has the same type anyway. */
    showCategories: Boolean = true,
    showHidden: Boolean = false,
    /** Null hides the switch. */
    onShowHidden: ((Boolean) -> Unit)? = null
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = Dimens.xl).padding(bottom = Dimens.xl)) {
            Text(stringResource(R.string.sort_title), style = MaterialTheme.typography.titleLargeEmphasized)
            Spacer(Modifier.height(Dimens.md))
            val labels = mapOf(
                SortBy.NAME to R.string.sort_name,
                SortBy.DATE to R.string.sort_date,
                SortBy.SIZE to R.string.sort_size,
                SortBy.TYPE to R.string.sort_type,
                SortBy.ADDED to R.string.sort_date_added
            )
            SortBy.entries.forEach { by ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .selectable(selected = sort.by == by, role = Role.RadioButton) { onSort(sort.copy(by = by)) }
                        .padding(vertical = Dimens.xs)
                ) {
                    RadioButton(selected = sort.by == by, onClick = null, modifier = Modifier.padding(Dimens.md))
                    Text(stringResource(labels.getValue(by)), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Spacer(Modifier.height(Dimens.md))
            // Connected button group for direction.
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween), modifier = Modifier.fillMaxWidth()) {
                ToggleButton(
                    checked = sort.ascending,
                    onCheckedChange = { onSort(sort.copy(ascending = true)) },
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.sort_ascending)) }
                ToggleButton(
                    checked = !sort.ascending,
                    onCheckedChange = { onSort(sort.copy(ascending = false)) },
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.sort_descending)) }
            }
            FilterSection(filter, onFilter, extensions, showCategories)
            if (onShowHidden != null) {
                Spacer(Modifier.height(Dimens.lg))
                ToggleButton(
                    checked = showHidden,
                    onCheckedChange = onShowHidden,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(if (showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(ToggleButtonDefaults.IconSize))
                    Spacer(Modifier.width(Dimens.sm))
                    Text(stringResource(R.string.show_hidden_files))
                }
            }
        }
    }
}

@Composable
private fun FilterSection(filter: FileFilter, onFilter: (FileFilter) -> Unit, extensions: List<String>, showCategories: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = Dimens.xl)) {
        Text(stringResource(R.string.filter_title), style = MaterialTheme.typography.titleLargeEmphasized, modifier = Modifier.weight(1f))
        TextButton(onClick = { onFilter(FileFilter.NONE) }, enabled = filter.isActive) { Text(stringResource(R.string.filter_clear)) }
    }
    // Tapping a chip that is on switches it off again.
    if (showCategories) ChipGroup(R.string.sort_type, FileCategory.entries - FileCategory.DOWNLOADS, { it == filter.category }, { stringResource(it.titleRes) }) {
        onFilter(filter.copy(category = it.takeIf { c -> c != filter.category }))
    }
    ChipGroup(R.string.sort_size, SizeRange.entries, { it == filter.size }, { it.label() }) {
        onFilter(filter.copy(size = it.takeIf { r -> r != filter.size }))
    }
    ChipGroup(R.string.sort_date_added, FILTER_DAYS, { it == filter.addedWithinDays }, { pluralStringResource(R.plurals.filter_last_days, it, it) }) {
        onFilter(filter.copy(addedWithinDays = it.takeIf { d -> d != filter.addedWithinDays }))
    }
    ChipGroup(R.string.sort_date, FILTER_DAYS, { it == filter.withinDays }, { pluralStringResource(R.plurals.filter_last_days, it, it) }) {
        onFilter(filter.copy(withinDays = it.takeIf { d -> d != filter.withinDays }))
    }
    if (extensions.isNotEmpty()) ChipGroup(R.string.filter_extension, extensions, { it in filter.extensions }, { "\u200E.$it" }) { // LRM: keeps the dot in front in right-to-left languages
        onFilter(filter.copy(extensions = if (it in filter.extensions) filter.extensions - it else filter.extensions + it))
    }
}

@Composable
private fun SizeRange.label(): String = when {
    min == 0L -> "< " + formatSize(max)
    max == Long.MAX_VALUE -> "≥ " + formatSize(min)
    else -> formatSize(min) + " – " + formatSize(max)
}

@Composable
private fun <T> ChipGroup(titleRes: Int, options: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    Text(stringResource(titleRes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = Dimens.md))
    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        options.forEach { option -> FilterChip(selected(option), { onPick(option) }, { Text(label(option)) }) }
    }
}

/** Says that files are hidden by a filter, and lets the user lift it. */
@Composable
fun FilterBanner(filter: FileFilter, shown: Int, total: Int, onClear: () -> Unit) {
    AnimatedVisibility(filter.isActive) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .padding(horizontal = Dimens.gutter, vertical = Dimens.xs)
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(start = Dimens.lg)
        ) {
            Icon(Icons.Rounded.FilterList, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                stringResource(R.string.filter_active, shown, total), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f).padding(horizontal = Dimens.md)
            )
            TextButton(onClick = onClear) { Text(stringResource(R.string.filter_clear)) }
        }
    }
}

@Composable
fun DetailsSheet(item: StorageItem, load: suspend (StorageItem) -> FileDetails, onDismiss: () -> Unit) {
    val details by produceState<FileDetails?>(null, item) { value = load(item) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = Dimens.xl).padding(bottom = Dimens.xl)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileThumbnail(item.path, item.isDirectory, item.extension, size = 56.dp)
                Spacer(Modifier.width(Dimens.lg))
                Text(item.name, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(Dimens.xl))
            DetailLine(R.string.details_path, item.path)
            DetailLine(R.string.details_modified, formatDate(item.lastModified))
            if (!item.isDirectory) DetailLine(R.string.details_type, item.mimeType ?: item.extension.uppercase())
            val d = details
            if (d == null) {
                LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                DetailLine(R.string.details_size, formatSize(d.totalBytes))
                if (item.isDirectory) {
                    DetailLine(
                        R.string.details_contains,
                        pluralStringResource(R.plurals.file_count, d.fileCount, d.fileCount) + ", " +
                            pluralStringResource(R.plurals.folder_count, d.folderCount, d.folderCount)
                    )
                }
            }
        }
    }
}

@Composable
internal fun DetailLine(labelRes: Int, value: String) {
    Column(Modifier.padding(vertical = Dimens.sm)) {
        Text(stringResource(labelRes), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

internal enum class NameValidationError { BLANK, SLASH, RESERVED }

internal fun validateEntryName(input: String): NameValidationError? {
    val trimmed = input.trim()
    return when {
        trimmed.isEmpty() -> NameValidationError.BLANK
        '/' in trimmed || '\u0000' in trimmed -> NameValidationError.SLASH
        trimmed == "." || trimmed == ".." -> NameValidationError.RESERVED
        else -> null
    }
}

/** Single text field dialog for rename / new folder / new file. Pre-selects the name without its extension. */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember {
        val end = initial.lastIndexOf('.').takeIf { it > 0 } ?: initial.length
        mutableStateOf(TextFieldValue(initial, TextRange(0, end)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val error = validateEntryName(value.text)
    val valid = error == null
    val errorRes = when (error) {
        NameValidationError.SLASH -> R.string.error_invalid_name
        NameValidationError.RESERVED -> R.string.error_op_invalid_name
        NameValidationError.BLANK, null -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                isError = errorRes != null,
                supportingText = errorRes?.let { res -> { Text(stringResource(res)) } },
                label = { Text(stringResource(R.string.label_name)) },
                modifier = Modifier.focusRequester(focus)
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(value.text) }, enabled = valid) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** ZIP name + optional AES password. */
@Composable
fun CompressDialog(
    defaultName: String,
    onConfirm: (name: String, password: String?, format: ArchiveFormat) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable { mutableStateOf(defaultName) }
    var format by rememberSaveable { mutableStateOf(ArchiveFormat.ZIP) }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.compress_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.md)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_archive_name)) },
                    suffix = { Text(".${format.extension}") }
                )
                Text(stringResource(R.string.compress_format_label), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween), modifier = Modifier.fillMaxWidth()) {
                    val formats = ArchiveFormat.Writable
                    formats.forEachIndexed { index, option ->
                        ToggleButton(
                            checked = format == option,
                            onCheckedChange = { format = option },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                formats.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = PaddingValues(horizontal = Dimens.xs),
                            modifier = Modifier.weight(1f)
                        ) { Text(stringResource(option.labelRes), maxLines = 1) }
                    }
                }
                if (format.passwordOnWrite) {
                    PasswordField(password, { password = it }, showPassword, { showPassword = it }, R.string.compress_password_hint)
                }
                Text(
                    stringResource(if (format.passwordOnWrite) R.string.compress_password_help else R.string.compress_password_zip_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, password.takeIf { format.passwordOnWrite && it.isNotEmpty() }, format) }, enabled = name.isNotBlank() && '/' !in name) {
                Text(stringResource(R.string.compress_button))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun ExtractDialog(
    archiveName: String,
    onConfirm: (password: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.extract_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.md)) {
                Text(stringResource(R.string.extract_dialog_body, archiveName), style = MaterialTheme.typography.bodyMedium)
                if (ArchiveFormat.of(archiveName)?.passwordOnRead != false) {
                    PasswordField(password, { password = it }, showPassword, { showPassword = it }, R.string.extract_password_hint)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(password.ifEmpty { null }) }) { Text(stringResource(R.string.extract_button)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Asks for the password of an encrypted archive entry before opening it. */
@Composable
fun ArchivePasswordDialog(entryName: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.md)) {
                Text(stringResource(R.string.archive_password_body, entryName), style = MaterialTheme.typography.bodyMedium)
                PasswordField(password, { password = it }, showPassword, { showPassword = it }, R.string.archive_password_label)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty()) { Text(stringResource(R.string.archive_unlock)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    visible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    labelRes: Int
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(stringResource(labelRes)) },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { onVisibleChange(!visible) }) {
                Icon(
                    if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = stringResource(if (visible) R.string.cd_hide_password else R.string.cd_show_password)
                )
            }
        }
    )
}

@Composable
/** Starts on the Recycle bin, or on permanent when Settings says so; [permanentOnly] skips the bin (e.g. deleting from the bin itself). */
fun DeleteDialog(count: Int, onConfirm: (permanent: Boolean) -> Unit, onDismiss: () -> Unit, permanentOnly: Boolean = false) {
    val byDefault = LocalDeletePermanently.current
    val openSettings = LocalOpenSettings.current
    var permanent by rememberSaveable { mutableStateOf(permanentOnly || byDefault) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(pluralStringResource(if (permanent) R.plurals.delete_title else R.plurals.trash_title, count, count)) },
        text = {
            Column {
                Text(stringResource(if (permanent) R.string.delete_body else R.string.trash_body))
                if (!permanentOnly) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .padding(top = Dimens.md)
                            .clip(MaterialTheme.shapes.small)
                            .toggleable(value = permanent, role = Role.Checkbox, onValueChange = { permanent = it })
                    ) {
                        Checkbox(checked = permanent, onCheckedChange = null)
                        Spacer(Modifier.width(Dimens.sm))
                        Text(stringResource(R.string.delete_permanently))
                    }
                    TextButton(onClick = { onDismiss(); openSettings() }, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.delete_default_link), textDecoration = TextDecoration.Underline)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(permanent) }) {
                if (permanent) Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                else Text(stringResource(R.string.action_move_to_bin))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

private val ArchiveFormat.labelRes: Int
    get() = when (this) {
        ArchiveFormat.ZIP -> R.string.compress_format_zip
        ArchiveFormat.SEVEN_Z -> R.string.compress_format_7z
        ArchiveFormat.TAR -> R.string.compress_format_tar
        else -> R.string.compress_format_tar_gz
    }
