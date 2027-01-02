package com.aiyu.findex.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.SectionHeader
import com.aiyu.findex.ui.components.SettingItem
import com.aiyu.findex.ui.components.groupedShape
import com.aiyu.findex.ui.components.icon
import com.aiyu.findex.ui.components.titleRes
import com.aiyu.findex.ui.theme.Dimens

/** Quick tools on Home. The names are saved in the settings, next to those of [FileCategory]: keep both unique. */
internal enum class HomeTool(@StringRes val titleRes: Int, val icon: ImageVector) {
    CLEANER(R.string.cleaner_title, Icons.Rounded.CleaningServices),
    WHATSAPP(R.string.whatsapp_cleaner_title, Icons.Rounded.Forum),
    ANALYZER(R.string.storage_graph_title, Icons.Rounded.PieChart),
    DUPLICATES(R.string.dup_title, Icons.Rounded.FileCopy)
}

/** Chooses which categories and quick tools Home shows. */
@Composable
internal fun HomeEditSheet(hidden: Set<String>, onShow: (name: String, shown: Boolean) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            contentPadding = PaddingValues(start = Dimens.lg, end = Dimens.lg, bottom = Dimens.xxl),
            verticalArrangement = Arrangement.spacedBy(Dimens.xxs)
        ) {
            item { SectionHeader(stringResource(R.string.section_categories)) }
            itemsIndexed(FileCategory.entries) { i, it ->
                ShownRow(stringResource(it.titleRes), it.icon, i, FileCategory.entries.size, it.name !in hidden) { shown -> onShow(it.name, shown) }
            }
            item { SectionHeader(stringResource(R.string.section_suggestions)) }
            itemsIndexed(HomeTool.entries) { i, it ->
                ShownRow(stringResource(it.titleRes), it.icon, i, HomeTool.entries.size, it.name !in hidden) { shown -> onShow(it.name, shown) }
            }
        }
    }
}

@Composable
private fun ShownRow(title: String, icon: ImageVector, index: Int, count: Int, shown: Boolean, onChange: (Boolean) -> Unit) {
    SettingItem(
        headlineContent = { Text(title) },
        supportingContent = {},
        leadingContent = { Icon(icon, null) },
        trailingContent = { Switch(checked = shown, onCheckedChange = null) },
        modifier = Modifier.clip(groupedShape(index, count)).toggleable(value = shown, role = Role.Switch, onValueChange = onChange)
    )
}
