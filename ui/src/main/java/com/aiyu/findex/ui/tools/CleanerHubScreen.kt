package com.aiyu.findex.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.components.ShapeIcon
import com.aiyu.findex.ui.navigation.AppCleanerRoute
import com.aiyu.findex.ui.navigation.CleanerRoute
import com.aiyu.findex.ui.navigation.DuplicatesRoute
import com.aiyu.findex.ui.navigation.InstagramRoute
import com.aiyu.findex.ui.navigation.LargeFilesRoute
import com.aiyu.findex.ui.navigation.TelegramRoute
import com.aiyu.findex.ui.navigation.WhatsAppRoute
import com.aiyu.findex.ui.theme.Dimens

private enum class HubTone { PRIMARY, SECONDARY, TERTIARY }

private data class HubEntry(
    val titleRes: Int,
    val descRes: Int,
    val icon: ImageVector,
    val shape: RoundedPolygon,
    val tone: HubTone,
    val route: Any
)

private val junkEntry = HubEntry(R.string.nav_storage_cleaner, R.string.cleaner_desc, Icons.Rounded.CleaningServices, MaterialShapes.Cookie9Sided, HubTone.PRIMARY, CleanerRoute)

private val appEntries = listOf(
    HubEntry(R.string.nav_whatsapp_cleaner, R.string.whatsapp_cleaner_desc, Icons.Rounded.Forum, MaterialShapes.Cookie6Sided, HubTone.SECONDARY, WhatsAppRoute),
    HubEntry(R.string.nav_telegram_cleaner, R.string.tg_hint, Icons.AutoMirrored.Rounded.Send, MaterialShapes.Clover4Leaf, HubTone.SECONDARY, TelegramRoute),
    HubEntry(R.string.nav_instagram_cleaner, R.string.ig_hint, Icons.Rounded.PhotoCamera, MaterialShapes.SoftBurst, HubTone.SECONDARY, InstagramRoute),
    HubEntry(R.string.nav_app_cleaner, R.string.app_cleaner_hint, Icons.Rounded.Apps, MaterialShapes.Cookie4Sided, HubTone.SECONDARY, AppCleanerRoute),
)

private val fileEntries = listOf(
    HubEntry(R.string.nav_duplicates, R.string.dup_desc, Icons.Rounded.FileCopy, MaterialShapes.Pill, HubTone.TERTIARY, DuplicatesRoute),
    HubEntry(R.string.nav_large_files, R.string.large_files_desc, Icons.Rounded.SdStorage, MaterialShapes.Sunny, HubTone.TERTIARY, LargeFilesRoute),
)

/** Every cleaner in one place: junk first, then per-app media, then file finders. */
@Composable
fun CleanerHubScreen(onBack: () -> Unit, onNavigate: (Any) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(stringResource(R.string.cleaner_hub_title)) },
                subtitle = { Text(stringResource(R.string.cleaner_hub_subtitle)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back)) } },
                scrollBehavior = scrollBehavior
            )
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp),
            contentPadding = PaddingValues(
                start = Dimens.gutter, end = Dimens.gutter,
                top = padding.calculateTopPadding() + Dimens.sm, bottom = padding.calculateBottomPadding() + Dimens.xl
            ),
            horizontalArrangement = Arrangement.spacedBy(Dimens.md),
            verticalArrangement = Arrangement.spacedBy(Dimens.md),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { HubCard(junkEntry, wide = true) { onNavigate(junkEntry.route) } }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(R.string.cleaner_hub_apps) }
            items(appEntries) { entry -> HubCard(entry) { onNavigate(entry.route) } }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(R.string.cleaner_hub_files) }
            items(fileEntries) { entry -> HubCard(entry) { onNavigate(entry.route) } }
        }
    }
}

@Composable
private fun SectionLabel(res: Int) {
    Text(
        stringResource(res),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = Dimens.xs, top = Dimens.md)
    )
}

@Composable
private fun HubCard(entry: HubEntry, wide: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (container, onContainer, accent, onAccent) = when (entry.tone) {
        HubTone.PRIMARY -> listOf(scheme.primaryContainer, scheme.onPrimaryContainer, scheme.primary, scheme.onPrimary)
        HubTone.SECONDARY -> listOf(scheme.surfaceContainerHigh, scheme.onSurface, scheme.secondaryContainer, scheme.onSecondaryContainer)
        HubTone.TERTIARY -> listOf(scheme.surfaceContainerHigh, scheme.onSurface, scheme.tertiaryContainer, scheme.onTertiaryContainer)
    }
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = onContainer),
        modifier = Modifier.fillMaxWidth().heightIn(min = if (wide) 0.dp else 168.dp)
    ) {
        Column(Modifier.padding(Dimens.lg)) {
            ShapeIcon(
                icon = entry.icon, shape = entry.shape, container = accent, content = onAccent,
                size = if (wide) 64.dp else 52.dp, iconSize = if (wide) 32.dp else 26.dp
            )
            Spacer(Modifier.size(Dimens.md))
            Text(stringResource(entry.titleRes), style = if (wide) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            Text(
                stringResource(entry.descRes),
                style = MaterialTheme.typography.bodyMedium,
                color = if (entry.tone == HubTone.PRIMARY) onContainer else scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Dimens.xs)
            )
        }
    }
}
