package com.aiyu.findex.ui.sync

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.aiyu.findex.core.db.SyncJobEntity
import com.aiyu.findex.core.network.NetworkServer
import com.aiyu.findex.core.network.SmbRepository
import com.aiyu.findex.core.sync.ConflictPolicy
import com.aiyu.findex.core.sync.FolderSyncScheduler
import com.aiyu.findex.core.sync.SyncDirection
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.SectionHeader
import com.aiyu.findex.ui.components.groupedShape
import com.aiyu.findex.ui.navigation.FolderSyncEditRoute
import com.aiyu.findex.ui.theme.Dimens
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@HiltViewModel
class SyncRulesViewModel @Inject constructor(
    private val scheduler: FolderSyncScheduler,
    smb: SmbRepository,
    handle: SavedStateHandle
) : ViewModel() {
    private val route = handle.toRoute<FolderSyncEditRoute>()

    /** Background jobs need a saved password, so servers that ask each time are left out. */
    val servers: StateFlow<Pair<List<NetworkServer>, Boolean>?> = smb.servers.map { all ->
        val usable = all.filter { it.rememberPassword || it.username.isEmpty() }
        usable to (usable.size < all.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _job = MutableStateFlow<SyncJobEntity?>(null)
    /** The job being edited, or a new one filled with defaults; null while loading. */
    val job: StateFlow<SyncJobEntity?> = _job.asStateFlow()

    private val _saved = MutableStateFlow(false)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()

    init {
        viewModelScope.launch {
            val root = Environment.getExternalStorageDirectory().absolutePath
            val source = route.source ?: "$root/DCIM/Camera"
            _job.value = scheduler.job(route.jobId) ?: SyncJobEntity(
                name = "",
                sourceDir = source,
                serverId = 0,
                remoteDir = "Findex/${File(source).name}"
            )
        }
    }

    fun save(job: SyncJobEntity) {
        viewModelScope.launch {
            val clean = job.copy(
                name = job.name.trim().ifEmpty { File(job.sourceDir).name },
                sourceDir = job.sourceDir.trim().trimEnd('/'),
                remoteDir = job.remoteDir.trim().trim('/')
            )
            val id = scheduler.save(clean)
            if (job.id == 0L) scheduler.runNow(clean.copy(id = id))
            _saved.value = true
        }
    }
}

private val directions = listOf(
    Triple(SyncDirection.TWO_WAY, R.string.sync_dir_two_way, R.string.sync_dir_two_way_desc),
    Triple(SyncDirection.UPLOAD, R.string.sync_dir_upload, R.string.sync_dir_upload_desc),
    Triple(SyncDirection.DOWNLOAD, R.string.sync_dir_download, R.string.sync_dir_download_desc)
)

private val conflicts = listOf(
    Triple(ConflictPolicy.NEWER, R.string.sync_conflict_newer, R.string.sync_conflict_newer_desc),
    Triple(ConflictPolicy.KEEP_BOTH, R.string.sync_conflict_keep_both, R.string.sync_conflict_keep_both_desc),
    Triple(ConflictPolicy.PHONE, R.string.sync_conflict_phone, R.string.sync_conflict_phone_desc),
    Triple(ConflictPolicy.SERVER, R.string.sync_conflict_server, R.string.sync_conflict_server_desc),
    Triple(ConflictPolicy.SKIP, R.string.sync_conflict_skip, R.string.sync_conflict_skip_desc)
)

internal val syncIntervals = listOf(0 to R.string.sync_interval_manual, 6 to R.string.sync_interval_6h, 24 to R.string.sync_interval_daily, 168 to R.string.sync_interval_weekly)

internal fun SyncDirection.labelRes() = directions.first { it.first == this }.second

/** The rules page of one sync job: folders, direction, conflicts, deletions, filters, schedule. */
@Composable
fun SyncRulesScreen(onBack: () -> Unit, viewModel: SyncRulesViewModel = hiltViewModel()) {
    val loaded by viewModel.job.collectAsStateWithLifecycle()
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    LaunchedEffect(saved) { if (saved) onBack() }
    val start = loaded ?: return
    val usable = servers?.first.orEmpty()

    var source by rememberSaveable { mutableStateOf(start.sourceDir) }
    var serverId by rememberSaveable { mutableStateOf(start.serverId) }
    var remote by rememberSaveable { mutableStateOf(start.remoteDir) }
    var direction by rememberSaveable { mutableStateOf(start.direction) }
    var conflict by rememberSaveable { mutableStateOf(start.conflict) }
    var mirror by rememberSaveable { mutableStateOf(start.mirrorDeletes) }
    var skipHidden by rememberSaveable { mutableStateOf(start.skipHidden) }
    var excludes by rememberSaveable { mutableStateOf(start.excludes) }
    var hours by rememberSaveable { mutableStateOf(start.intervalHours) }
    var wifiOnly by rememberSaveable { mutableStateOf(start.wifiOnly) }
    var charging by rememberSaveable { mutableStateOf(start.chargingOnly) }
    var name by rememberSaveable { mutableStateOf(start.name) }

    val chosen = serverId.takeIf { id -> usable.any { it.id == id } } ?: usable.firstOrNull()?.id
    val sourceOk = File(source.trim()).isDirectory
    val root = Environment.getExternalStorageDirectory().absolutePath
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(if (start.id == 0L) R.string.sync_add else R.string.sync_edit)) },
                subtitle = { Text(stringResource(R.string.sync_rules_subtitle)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = Dimens.gutter, end = Dimens.gutter,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Dimens.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.sm),
            modifier = Modifier.fillMaxSize().imePadding()
        ) {
            item { SectionHeader(stringResource(R.string.sync_section_folders)) }
            item {
                OutlinedTextField(
                    value = source,
                    onValueChange = { source = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.sync_field_source)) },
                    isError = !sourceOk,
                    supportingText = { Text(stringResource(if (sourceOk) R.string.sync_field_source_help else R.string.sync_error_source)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    listOf("DCIM/Camera", Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DOWNLOADS).forEach { sub ->
                        val path = "$root/$sub"
                        if (File(path).isDirectory) {
                            FilterChip(
                                selected = source == path,
                                onClick = { source = path; remote = "Findex/${File(path).name}" },
                                label = { Text(sub.substringAfterLast('/')) }
                            )
                        }
                    }
                }
            }
            item { Text(stringResource(R.string.sync_field_server), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = Dimens.sm)) }
            item {
                if (servers != null && usable.isEmpty()) {
                    Text(stringResource(R.string.sync_no_servers), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    usable.forEach { s -> FilterChip(selected = chosen == s.id, onClick = { serverId = s.id }, label = { Text(s.label, maxLines = 1) }) }
                }
                if (servers?.second == true) {
                    Text(stringResource(R.string.sync_locked_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                OutlinedTextField(
                    value = remote,
                    onValueChange = { remote = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.sync_field_remote)) },
                    supportingText = { Text(stringResource(R.string.sync_field_remote_help)) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            item { SectionHeader(stringResource(R.string.sync_section_direction)) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween), modifier = Modifier.fillMaxWidth()) {
                    directions.forEachIndexed { index, (d, label, _) ->
                        ToggleButton(
                            checked = direction == d.name,
                            onCheckedChange = { direction = d.name },
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                directions.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = PaddingValues(horizontal = Dimens.xs),
                            modifier = Modifier.weight(1f).heightIn(min = Dimens.minTouch)
                        ) { Text(stringResource(label), maxLines = 1) }
                    }
                }
                Text(
                    stringResource(directions.first { it.first.name == direction }.third),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = Dimens.sm, start = Dimens.xs)
                )
            }

            if (direction == SyncDirection.TWO_WAY.name) {
                item { SectionHeader(stringResource(R.string.sync_section_conflicts)) }
                conflicts.forEachIndexed { index, (policy, label, desc) ->
                    item(key = policy.name) {
                        ChoiceRow(label, desc, selected = conflict == policy.name, shapeIndex = index, count = conflicts.size) { conflict = policy.name }
                    }
                }
            }

            item { SectionHeader(stringResource(R.string.sync_section_files)) }
            item { ToggleRow(Icons.Rounded.DeleteSweep, R.string.sync_mirror_deletes, R.string.sync_mirror_deletes_desc, mirror, 0, 2) { mirror = it } }
            item { ToggleRow(Icons.Rounded.VisibilityOff, R.string.sync_skip_hidden, R.string.sync_skip_hidden_desc, skipHidden, 1, 2) { skipHidden = it } }
            item {
                OutlinedTextField(
                    value = excludes,
                    onValueChange = { excludes = it },
                    label = { Text(stringResource(R.string.sync_excludes)) },
                    placeholder = { Text("*.tmp, .thumbnails") },
                    supportingText = { Text(stringResource(R.string.sync_excludes_help)) },
                    modifier = Modifier.fillMaxWidth().padding(top = Dimens.sm)
                )
            }

            item { SectionHeader(stringResource(R.string.sync_interval)) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                    syncIntervals.forEach { (h, res) -> FilterChip(selected = hours == h, onClick = { hours = h }, label = { Text(stringResource(res)) }) }
                }
            }
            if (hours > 0) {
                item { ToggleRow(Icons.Rounded.Wifi, R.string.sync_wifi_only, R.string.sync_wifi_only_desc, wifiOnly, 0, 2) { wifiOnly = it } }
                item { ToggleRow(Icons.Rounded.BatteryChargingFull, R.string.sync_charging_only, R.string.sync_charging_only_desc, charging, 1, 2) { charging = it } }
            }

            item {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.sync_field_name)) },
                    placeholder = { Text(File(source).name) },
                    modifier = Modifier.fillMaxWidth().padding(top = Dimens.md)
                )
            }
            item {
                Button(
                    onClick = {
                        chosen?.let {
                            viewModel.save(
                                start.copy(
                                    name = name, sourceDir = source, serverId = it, remoteDir = remote,
                                    direction = direction, conflict = conflict, mirrorDeletes = mirror,
                                    skipHidden = skipHidden, excludes = excludes, intervalHours = hours,
                                    wifiOnly = wifiOnly, chargingOnly = charging
                                )
                            )
                        }
                    },
                    enabled = sourceOk && chosen != null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Dimens.minTouch).padding(top = Dimens.sm)
                ) { Text(stringResource(if (start.id == 0L) R.string.sync_save else R.string.sync_save_changes)) }
            }
        }
    }
}

@Composable
private fun ChoiceRow(titleRes: Int, descRes: Int, selected: Boolean, shapeIndex: Int, count: Int, onClick: () -> Unit) {
    val shape = groupedShape(shapeIndex, count)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(shape).selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
    ) {
        ListItem(
            headlineContent = { Text(stringResource(titleRes)) },
            supportingContent = { Text(stringResource(descRes)) },
            leadingContent = { RadioButton(selected = selected, onClick = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, titleRes: Int, descRes: Int, checked: Boolean, shapeIndex: Int, count: Int, onChange: (Boolean) -> Unit) {
    val shape = groupedShape(shapeIndex, count)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().clip(shape).toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
    ) {
        ListItem(
            headlineContent = { Text(stringResource(titleRes)) },
            supportingContent = { Text(stringResource(descRes)) },
            leadingContent = { Icon(icon, null) },
            trailingContent = { Switch(checked = checked, onCheckedChange = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}
