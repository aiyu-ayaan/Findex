package com.aiyu.findex.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.toSize
import com.aiyu.findex.ui.theme.Dimens

/** Window width breakpoint for Material's "expanded" class: tablets in landscape, unfolded foldables, desktop windows. */
val ExpandedWidth = 840.dp

/** Width left for a screen's content after side panels (permanent drawer, tab rail); null = whole window. */
val LocalContentWidth = compositionLocalOf<Dp?> { null }

/** Measures the available width and exposes it as [LocalContentWidth] to [content]. */
@Composable
fun ProvideContentWidth(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        CompositionLocalProvider(LocalContentWidth provides maxWidth) { content() }
    }
}

private val LocalWindowSize = compositionLocalOf<DpSize?> { null }

/**
 * Root of the app: measures the space the window really has. `LocalWindowInfo.containerSize` is read only when the
 * configuration changes, and a phone that still reports the old bounds then keeps its landscape layout in portrait.
 */
@Composable
fun ProvideWindowSize(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalWindowSize provides DpSize(maxWidth, maxHeight)) { content() }
    }
}

@Composable
private fun windowSize(): DpSize =
    LocalWindowSize.current ?: with(LocalDensity.current) { LocalWindowInfo.current.containerSize.toSize().toDpSize() }

@Composable
fun windowWidth(): Dp = windowSize().width

/** Phones in landscape: too short for stacked bars over a picture. */
@Composable
fun isShortWindow(): Boolean = windowSize().height < 480.dp

/** Set while a full-screen viewer is open, so the navigation rail or side drawer makes room for it. */
val LocalHideNavigation = staticCompositionLocalOf { mutableStateOf(false) }

/** Expanded windows get a permanent drawer and the explorer's tab rail. */
@Composable
fun isExpandedWidth(): Boolean = windowWidth() >= ExpandedWidth

/**
 * Horizontal list padding that caps content at [Dimens.contentMaxWidth] on wide windows,
 * so the list still scrolls edge to edge instead of shrinking into a centred column.
 */
@Composable
fun readableGutter(): Dp = max(Dimens.gutter, ((LocalContentWidth.current ?: windowWidth()) - Dimens.contentMaxWidth) / 2)
