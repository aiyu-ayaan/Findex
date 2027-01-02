package com.aiyu.findex.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import com.aiyu.findex.core.model.FileCategory
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.SectionHeader
import com.aiyu.findex.ui.components.SettingItem
import com.aiyu.findex.ui.components.groupedShape
import com.aiyu.findex.ui.components.icon
import com.aiyu.findex.ui.components.titleRes
import com.aiyu.findex.ui.theme.Dimens

/** Quick tools on Home. The names are saved in the settings, next to those of [FileCategory]: keep both unique. */
enum class HomeTool(@StringRes val titleRes: Int, @StringRes val descRes: Int, val icon: ImageVector) {
    CLEANER(R.string.cleaner_title, R.string.cleaner_desc, Icons.Rounded.CleaningServices),
    WHATSAPP(R.string.whatsapp_cleaner_title, R.string.whatsapp_cleaner_desc, Icons.Rounded.Forum),
    ANALYZER(R.string.storage_graph_title, R.string.storage_graph_desc, Icons.Rounded.PieChart),
    DUPLICATES(R.string.dup_title, R.string.dup_desc, Icons.Rounded.FileCopy)
}

/** In the saved [order]; entries it doesn't name (new in an update) keep their default order at the end. */
internal fun <T : Enum<T>> List<T>.inOrder(order: List<String>): List<T> =
    sortedBy { entry -> order.indexOf(entry.name).let { if (it < 0) Int.MAX_VALUE else it } }

private class HomeEntry(val name: String, @StringRes val titleRes: Int, val icon: ImageVector)

/** Chooses which categories and quick tools Home shows, and in which order. */
@Composable
internal fun HomeEditSheet(
    categories: List<FileCategory>,
    tools: List<HomeTool>,
    hidden: Set<String>,
    onShow: (name: String, shown: Boolean) -> Unit,
    onOrder: (names: List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Dimens.xxs),
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(start = Dimens.lg, end = Dimens.lg, bottom = Dimens.xxl)
        ) {
            SectionHeader(stringResource(R.string.section_categories))
            EntryGroup(categories.map { HomeEntry(it.name, it.titleRes, it.icon) }, hidden, onShow, onOrder)
            SectionHeader(stringResource(R.string.section_suggestions))
            EntryGroup(tools.map { HomeEntry(it.name, it.titleRes, it.icon) }, hidden, onShow, onOrder)
        }
    }
}

@Composable
private fun EntryGroup(saved: List<HomeEntry>, hidden: Set<String>, onShow: (String, Boolean) -> Unit, onOrder: (List<String>) -> Unit) {
    val names = saved.map { it.name }
    // The order while dragging; it is saved when the finger lifts.
    var order by remember(names) { mutableStateOf(names) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(1f) }
    val gap = with(LocalDensity.current) { Dimens.xxs.toPx() }
    val haptics = LocalHapticFeedback.current
    val save by rememberUpdatedState(onOrder)
    fun moved(name: String, step: Int): List<String>? {
        val from = order.indexOf(name)
        val to = from + step
        return if (to in order.indices) order.toMutableList().apply { add(to, removeAt(from)) } else null
    }

    order.forEachIndexed { index, name ->
        val entry = saved.first { it.name == name }
        key(name) {
            val up = stringResource(R.string.move_up)
            val down = stringResource(R.string.move_down)
            SettingItem(
                headlineContent = { Text(stringResource(entry.titleRes)) },
                supportingContent = {},
                leadingContent = { Icon(entry.icon, null) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = name !in hidden, onCheckedChange = null)
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .pointerInput(name) {
                                    detectVerticalDragGestures(
                                        onDragStart = { dragged = name; offset = 0f; haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
                                        onDragEnd = { dragged = null; save(order) },
                                        onDragCancel = { dragged = null; save(order) }
                                    ) { change, amount ->
                                        change.consume()
                                        offset += amount
                                        val step = if (offset > 0) 1 else -1
                                        if (kotlin.math.abs(offset) > rowHeight / 2) moved(name, step)?.let {
                                            order = it
                                            offset -= step * (rowHeight + gap)
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        }
                                    }
                                }
                                .size(Dimens.minTouch)
                                .padding(Dimens.md)
                        )
                    }
                },
                modifier = Modifier
                    .zIndex(if (dragged == name) 1f else 0f)
                    .onSizeChanged { rowHeight = it.height.toFloat() }
                    .graphicsLayer { translationY = if (dragged == name) offset else 0f }
                    .clip(if (dragged == name) MaterialTheme.shapes.large else groupedShape(index, order.size))
                    .toggleable(value = name !in hidden, role = Role.Switch, onValueChange = { onShow(name, it) })
                    .semantics {
                        customActions = listOfNotNull(
                            moved(name, -1)?.let { CustomAccessibilityAction(up) { save(it); true } },
                            moved(name, 1)?.let { CustomAccessibilityAction(down) { save(it); true } }
                        )
                    }
            )
        }
    }
}
