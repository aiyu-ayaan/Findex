package com.aiyu.findex.ui.sync

import android.os.Environment
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.aiyu.findex.core.db.SyncJobEntity
import com.aiyu.findex.core.network.NetworkServer
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.sync.FolderSync
import com.aiyu.findex.core.sync.FolderSyncScheduler
import com.aiyu.findex.core.sync.SyncDirection
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.ShapeIcon
import com.aiyu.findex.ui.explorer.ActionRow
import com.aiyu.findex.ui.theme.Dimens
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class SyncUiState(
    val jobs: List<SyncJobEntity> = emptyList(),
    val running: Set<Long> = emptySet(),
    /** Servers a background job can use: the password is saved, so no unlock prompt is needed. */
    val servers: List<NetworkServer> = emptyList(),
    val serverNames: Map<Long, String> = emptyMap(),
    val hasLockedServers: Boolean = false
)

@HiltViewModel
class FolderSyncViewModel @Inject constructor(
    private val scheduler: FolderSyncScheduler,
    smb: SmbRepository
) : ViewModel() {
    val state: StateFlow<SyncUiState> = combine(scheduler.jobs, scheduler.running, smb.servers) { jobs, running, servers ->
        val usable = servers.filter { it.rememberPassword || it.username.isEmpty() }
        SyncUiState(jobs, running, usable, servers.associate { it.id to it.label }, usable.size < servers.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SyncUiState())

    fun runNow(job: SyncJobEntity) = scheduler.runNow(job)

    fun delete(id: Long) { viewModelScope.launch { scheduler.delete(id) } }
}

/** Sync jobs; [onEdit] opens the rules page (null id for a new job). */
@Composable
fun FolderSyncScreen(onBack: () -> Unit, onEdit: (Long?) -> Unit, viewModel: FolderSyncViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var menuFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.sync_title)) },
                subtitle = { Text(stringResource(R.string.sync_subtitle)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                scrollBehavior = scrollBehavior
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onEdit(null) },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(R.string.sync_add)) }
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = Dimens.gutter, end = Dimens.gutter,
                top = padding.calculateTopPadding() + Dimens.sm, bottom = padding.calculateBottomPadding() + Dimens.xxl * 2
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.md),
            modifier = Modifier.fillMaxSize()
        ) {
            if (state.jobs.isEmpty()) {
                item {
                    Text(stringResource(R.string.sync_empty), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(state.jobs, key = { it.id }) { job ->
                SyncJobCard(job, state.serverNames[job.serverId], running = job.id in state.running, onClick = { menuFor = job.id })
            }
        }
    }

    state.jobs.firstOrNull { it.id == menuFor }?.let { job ->
        ModalBottomSheet(onDismissRequest = { menuFor = null }) {
            Column(Modifier.navigationBarsPadding().padding(bottom = Dimens.lg)) {
                Text(job.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = Dimens.xl, vertical = Dimens.sm))
                ActionRow(Icons.Rounded.Sync, R.string.sync_run_now) { viewModel.runNow(job); menuFor = null }
                ActionRow(Icons.Rounded.Tune, R.string.sync_edit) { menuFor = null; onEdit(job.id) }
                ActionRow(Icons.Rounded.Delete, R.string.sync_delete, MaterialTheme.colorScheme.error) { deleting = job.id; menuFor = null }
            }
        }
    }
    state.jobs.firstOrNull { it.id == deleting }?.let { job ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(Icons.Rounded.Delete, null) },
            title = { Text(stringResource(R.string.sync_delete_title, job.name)) },
            text = { Text(stringResource(R.string.sync_delete_body)) },
            confirmButton = { TextButton(onClick = { viewModel.delete(job.id); deleting = null }) { Text(stringResource(R.string.sync_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun SyncJobCard(job: SyncJobEntity, serverName: String?, running: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(Dimens.lg)) {
            ShapeIcon(
                icon = Icons.Rounded.Backup,
                shape = MaterialShapes.Cookie6Sided,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Column(Modifier.weight(1f).padding(start = Dimens.lg), verticalArrangement = Arrangement.spacedBy(Dimens.xs)) {
                Text(job.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${job.sourceDir} → ${serverName ?: "?"}/${job.remoteDir}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Text(
                    stringResource(runCatching { SyncDirection.valueOf(job.direction) }.getOrDefault(SyncDirection.TWO_WAY).labelRes()) + " · " +
                        stringResource(syncIntervals.firstOrNull { it.first == job.intervalHours }?.second ?: R.string.sync_interval_manual),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (running) {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    Text(lastRunText(job), style = MaterialTheme.typography.bodySmall, color = if (job.lastError != null || job.lastFailed > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun lastRunText(job: SyncJobEntity): String {
    if (job.lastRunAt == 0L) return stringResource(R.string.sync_never_run)
    val ago = DateUtils.getRelativeTimeSpanString(job.lastRunAt).toString()
    val error = job.lastError
    return when (error) {
        null -> listOfNotNull(
            stringResource(R.string.sync_last_run, ago),
            pluralStringResource(R.plurals.sync_uploaded, job.lastUploaded, job.lastUploaded),
            pluralStringResource(R.plurals.sync_downloaded, job.lastDownloaded, job.lastDownloaded).takeIf { job.lastDownloaded > 0 },
            pluralStringResource(R.plurals.sync_deleted, job.lastDeleted, job.lastDeleted).takeIf { job.lastDeleted > 0 },
            pluralStringResource(R.plurals.sync_conflicts, job.lastConflicts, job.lastConflicts).takeIf { job.lastConflicts > 0 },
            pluralStringResource(R.plurals.sync_failed, job.lastFailed, job.lastFailed).takeIf { job.lastFailed > 0 }
        ).joinToString(" · ")
        FolderSync.ERROR_SOURCE_MISSING -> stringResource(R.string.sync_error_source)
        FolderSync.ERROR_SERVER_MISSING -> stringResource(R.string.sync_error_server)
        FolderSync.ERROR_LOCKED -> stringResource(R.string.sync_error_locked)
        else -> stringResource(R.string.sync_error_other, error)
    }
}
