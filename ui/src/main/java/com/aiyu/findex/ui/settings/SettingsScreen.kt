package com.aiyu.findex.ui.settings

import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.aiyuayaan.dwell.FeedbackKind
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.foundation.clickable
import com.aiyu.findex.core.update.UpdateRepository
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.aiyu.findex.core.model.ThemeMode
import com.aiyu.findex.core.settings.AppLocale
import com.aiyu.findex.core.settings.SettingsRepository
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.readableGutter
import com.aiyu.findex.ui.components.SectionHeader
import com.aiyu.findex.ui.components.groupedShape
import com.aiyu.findex.ui.components.SettingItem
import com.aiyu.findex.ui.components.FeedbackDialog
import com.aiyu.findex.ui.theme.Dimens
import com.aiyu.findex.ui.theme.isDark
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(private val repo: SettingsRepository, updates: UpdateRepository) : ViewModel() {
    val installedVersion = updates.installedName

    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setTheme(mode: ThemeMode) = viewModelScope.launch { repo.setThemeMode(mode) }
    fun setDynamic(on: Boolean) = viewModelScope.launch { repo.setDynamicColor(on) }
    fun setAmoled(on: Boolean) = viewModelScope.launch { repo.setAmoled(on) }
    fun setHidden(on: Boolean) = viewModelScope.launch { repo.setShowHidden(on) }
    fun setStorageHistory(on: Boolean) = viewModelScope.launch { repo.setStorageHistory(on) }
    fun setGrid(on: Boolean) = viewModelScope.launch { repo.setGridView(on) }
    fun setTabBrowsing(on: Boolean) = viewModelScope.launch { repo.setTabBrowsing(on) }
    fun setDeletePermanently(on: Boolean) = viewModelScope.launch { repo.setDeletePermanently(on) }
    fun setBuiltInViewers(on: Boolean) = viewModelScope.launch { repo.setBuiltInViewers(on) }
    fun setCleanupReminder(on: Boolean) = viewModelScope.launch { repo.setCleanupReminder(on) }
    fun rated() = viewModelScope.launch { repo.setRated() }
    fun setAnalytics(on: Boolean) = viewModelScope.launch { repo.setAnalytics(on) }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenLanguage: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val loaded by viewModel.settings.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val appearanceCount = if (dynamicSupported) 4 else 3
    val currentLanguage = AppLocale.current(LocalContext.current)
    var feedback by rememberSaveable { mutableStateOf(false) }
    if (feedback) {
        FeedbackDialog(
            onDismiss = { feedback = false },
            // A rating given here ends the asking.
            onSent = { draft -> if (draft.kind == FeedbackKind.RATING) viewModel.rated() },
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.nav_settings)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        // Nothing until the saved values arrive: drawing defaults first makes switches slide into place.
        val settings = loaded ?: return@Scaffold
        LazyColumn(
            contentPadding = PaddingValues(
                start = readableGutter(), end = readableGutter(),
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + Dimens.xxl
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.xxs)
        ) {
            item { SectionHeader(stringResource(R.string.settings_appearance)) }
            item {
                Surface(shape = groupedShape(0, appearanceCount), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(Dimens.lg)) {
                        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(Dimens.md))
                        // Connected button group: one choice, shapes morph on selection.
                        val options = listOf(
                            Triple(ThemeMode.SYSTEM, R.string.settings_theme_system, Icons.Rounded.Contrast),
                            Triple(ThemeMode.LIGHT, R.string.settings_theme_light, Icons.Rounded.LightMode),
                            Triple(ThemeMode.DARK, R.string.settings_theme_dark, Icons.Rounded.DarkMode)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                            options.forEachIndexed { index, (mode, label, icon) ->
                                ToggleButton(
                                    checked = settings.themeMode == mode,
                                    onCheckedChange = { viewModel.setTheme(mode) },
                                    shapes = when (index) {
                                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(icon, contentDescription = null, modifier = Modifier.padding(end = Dimens.xs).height(ToggleButtonDefaults.IconSize))
                                    Text(stringResource(label), maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            item {
                SwitchRow(Icons.Rounded.NightsStay, R.string.settings_amoled, R.string.settings_amoled_desc, settings.amoled, viewModel::setAmoled, groupedShape(1, appearanceCount), enabled = settings.themeMode.isDark())
            }
            if (dynamicSupported) {
                item {
                    SwitchRow(Icons.Rounded.Palette, R.string.settings_dynamic_color, R.string.settings_dynamic_color_desc, settings.dynamicColor, viewModel::setDynamic, groupedShape(2, appearanceCount))
                }
            }
            item {
                SettingItem(
                    headlineContent = { Text(stringResource(R.string.settings_language)) },
                    supportingContent = {
                        Text(
                            if (currentLanguage.isEmpty()) {
                                stringResource(R.string.settings_language_system)
                            } else {
                                AppLocale.nativeName(currentLanguage)
                            }
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.Language, null) },
                    modifier = Modifier.clip(groupedShape(appearanceCount - 1, appearanceCount)).clickable(onClick = onOpenLanguage)
                )
            }
            item { SectionHeader(stringResource(R.string.settings_files)) }
            item { SwitchRow(Icons.Rounded.Visibility, R.string.show_hidden_files, R.string.settings_show_hidden_desc, settings.showHidden, viewModel::setHidden, groupedShape(0, 7)) }
            item { SwitchRow(Icons.Rounded.GridView, R.string.settings_grid, R.string.settings_grid_desc, settings.gridView, viewModel::setGrid, groupedShape(1, 7)) }
            item { SwitchRow(Icons.Rounded.Tab, R.string.settings_tabs, R.string.settings_tabs_desc, settings.tabBrowsing, viewModel::setTabBrowsing, groupedShape(2, 7)) }
            item { SwitchRow(Icons.Rounded.Preview, R.string.settings_builtin_viewers, R.string.settings_builtin_viewers_desc, settings.builtInViewers, viewModel::setBuiltInViewers, groupedShape(3, 7)) }
            item { SwitchRow(Icons.Rounded.DeleteForever, R.string.settings_delete_permanently, R.string.settings_delete_permanently_desc, settings.deletePermanently, viewModel::setDeletePermanently, groupedShape(4, 7)) }
            item { SwitchRow(Icons.Rounded.History, R.string.settings_storage_history, R.string.settings_storage_history_desc, settings.storageHistory, viewModel::setStorageHistory, groupedShape(5, 7)) }
            item { SwitchRow(Icons.Rounded.CleaningServices, R.string.settings_cleanup_reminder, R.string.settings_cleanup_reminder_desc, settings.cleanupReminder, viewModel::setCleanupReminder, groupedShape(6, 7)) }
            item { SectionHeader(stringResource(R.string.settings_updates)) }
            item {
                SettingItem(
                    headlineContent = { Text(stringResource(R.string.settings_updates)) },
                    supportingContent = { Text(stringResource(R.string.settings_updates_subtitle)) },
                    leadingContent = { Icon(Icons.Rounded.SystemUpdate, null) },
                    modifier = Modifier.clip(groupedShape(0, 1)).clickable(onClick = onOpenUpdates)
                )
            }
            item { SectionHeader(stringResource(R.string.settings_analytics_section)) }
            item { SwitchRow(Icons.Rounded.BarChart, R.string.settings_analytics, R.string.settings_analytics_desc, settings.analytics, viewModel::setAnalytics, groupedShape(0, 2)) }
            item {
                SettingItem(
                    headlineContent = { Text(stringResource(R.string.settings_feedback)) },
                    supportingContent = { Text(stringResource(R.string.settings_feedback_desc)) },
                    leadingContent = { Icon(Icons.Rounded.Feedback, null) },
                    modifier = Modifier.clip(groupedShape(1, 2)).clickable { feedback = true }
                )
            }
            item { SectionHeader(stringResource(R.string.settings_about)) }
            item {
                SettingItem(
                    headlineContent = { Text(stringResource(R.string.about_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_about_subtitle, viewModel.installedVersion)) },
                    leadingContent = { Icon(Icons.Rounded.Info, null) },
                    modifier = Modifier.clip(groupedShape(0, 1)).clickable(onClick = onOpenAbout)
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    icon: ImageVector,
    titleRes: Int,
    descRes: Int,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    shape: androidx.compose.ui.graphics.Shape,
    enabled: Boolean = true
) {
    // M3 disabled content opacity; the row's container stays solid so the group doesn't break up.
    val content = Modifier.alpha(if (enabled) 1f else 0.38f)
    SettingItem(
        headlineContent = { Text(stringResource(titleRes), content) },
        supportingContent = { Text(stringResource(descRes), content) },
        leadingContent = { Icon(icon, null, content) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier
            .clip(shape)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
    )
}

