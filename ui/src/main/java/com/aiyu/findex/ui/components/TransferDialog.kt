package com.aiyu.findex.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import com.aiyu.findex.core.model.Conflict
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.operation.PendingTransfer
import com.aiyu.findex.core.operation.TransferGate
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.util.formatDate
import com.aiyu.findex.ui.util.formatSize

/** The question a copy or move waits for. */
@Composable
internal fun TransferDialog(pending: PendingTransfer, gate: TransferGate) {
    when (pending) {
        is PendingTransfer.Dropped -> DropDialog(pending, gate)
        is PendingTransfer.Conflicts -> ConflictDialog(pending, gate)
    }
}

@Composable
private fun DropDialog(pending: PendingTransfer.Dropped, gate: TransferGate) {
    fun go(move: Boolean) {
        gate.cancel()
        gate.submit(pending.sources, pending.destinationDir, move)
    }
    AlertDialog(
        onDismissRequest = gate::cancel,
        title = { Text(pluralStringResource(R.plurals.drop_title, pending.sources.size, pending.sources.size)) },
        text = { Text(stringResource(R.string.drop_body, pending.destinationDir.trimEnd('/').substringAfterLast('/'))) },
        confirmButton = {
            TextButton(onClick = { go(move = true) }) { Text(stringResource(R.string.drop_move)) }
            TextButton(onClick = { go(move = false) }) { Text(stringResource(R.string.action_copy)) }
        },
        dismissButton = { TextButton(onClick = gate::cancel) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Asks for one name after the other; the check box answers for the rest of the same kind. */
@Composable
private fun ConflictDialog(pending: PendingTransfer.Conflicts, gate: TransferGate) {
    var choices by remember(pending) { mutableStateOf(emptyMap<String, Conflict>()) }
    var forRest by remember(pending) { mutableStateOf(false) }
    val open = pending.conflicts.filter { it.source.path !in choices }
    val current = open.firstOrNull() ?: return
    // Merging needs a folder on both sides; any other pair can only be kept twice or skipped.
    val isFolder = current.source.isDirectory && current.existing.isDirectory
    val isFile = !current.source.isDirectory && !current.existing.isDirectory
    val alike = open.drop(1).filter { it.source.isDirectory == current.source.isDirectory && it.existing.isDirectory == current.existing.isDirectory }

    fun choose(choice: Conflict) {
        val answered = if (forRest) alike + current else listOf(current)
        val all = choices + answered.associate { it.source.path to choice }
        if (pending.conflicts.all { it.source.path in all }) gate.resolve(pending, all) else { choices = all; forRest = false }
    }

    AlertDialog(
        onDismissRequest = gate::cancel,
        title = { Text(stringResource(R.string.conflict_title, current.source.name), maxLines = 3, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(if (isFolder) R.string.conflict_body_folder else R.string.conflict_body_file))
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    Side(R.string.conflict_new, current.source, Modifier.weight(1f))
                    Side(R.string.conflict_existing, current.existing, Modifier.weight(1f))
                }
                if (alike.isNotEmpty()) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimens.md),
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimens.minTouch)
                        .toggleable(value = forRest, role = Role.Checkbox, onValueChange = { forRest = it })
                ) {
                    Checkbox(checked = forRest, onCheckedChange = null)
                    Text(pluralStringResource(R.plurals.conflict_apply_rest, alike.size, alike.size))
                }
                if (isFolder) {
                    Choice(R.string.conflict_merge) { choose(Conflict.MERGE) }
                    Choice(R.string.conflict_merge_replace) { choose(Conflict.REPLACE) }
                }
                if (isFile) Choice(R.string.conflict_replace) { choose(Conflict.REPLACE) }
                Choice(R.string.conflict_keep_both) { choose(Conflict.KEEP_BOTH) }
                Choice(R.string.conflict_skip) { choose(Conflict.SKIP) }
            }
        },
        confirmButton = { TextButton(onClick = gate::cancel) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
private fun Choice(label: Int, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
}

@Composable
private fun Side(label: Int, item: StorageItem, modifier: Modifier) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest, modifier = modifier) {
        Column(Modifier.padding(Dimens.md)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelLargeEmphasized)
            if (!item.isDirectory) Text(formatSize(item.size), style = MaterialTheme.typography.bodySmall)
            Text(formatDate(item.lastModified), style = MaterialTheme.typography.bodySmall)
        }
    }
}
