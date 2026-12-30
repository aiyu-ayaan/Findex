package com.aiyu.findex.ui.components

import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.aiyu.findex.ui.R
import com.aiyu.findex.ui.theme.Dimens
import kotlinx.coroutines.delay

private const val DOTS = 5
private const val TICK_MS = 240L
private const val TICKS_PER_STEP = 10

/**
 * Animated "how to connect" card: data travels between a phone and a computer while the highlight walks through the
 * steps in [active]. All steps stay readable. [connected] ticks every step and stops the motion.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ConnectGuide(
    title: String,
    steps: List<String>,
    modifier: Modifier = Modifier,
    active: IntRange = steps.indices,
    towardsPhone: Boolean = false,
    connected: Boolean = false
) {
    val context = LocalContext.current
    var tick by remember(active) { mutableIntStateOf(0) }
    LaunchedEffect(active, connected) {
        // With animations turned off the guide stays still.
        if (connected || Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return@LaunchedEffect
        while (true) {
            delay(TICK_MS)
            tick++
        }
    }
    val current = active.first + (tick / TICKS_PER_STEP) % (active.last - active.first + 1)
    val lit = (tick % DOTS).let { if (towardsPhone) DOTS - 1 - it else it }
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(Dimens.xl), verticalArrangement = Arrangement.spacedBy(Dimens.md)) {
            // The title swaps in place, so "Connected" never pushes the steps down.
            AnimatedContent(
                targetState = connected,
                transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "title"
            ) { done ->
                Text(
                    if (done) stringResource(R.string.connect_done) else title,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = if (done) colors.primary else colors.onSurface
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dimens.md, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth()
            ) {
                ShapeIcon(Icons.Rounded.Smartphone, MaterialShapes.Cookie9Sided, colors.primaryContainer, colors.onPrimaryContainer, size = Dimens.xxxl + Dimens.sm)
                repeat(DOTS) { i ->
                    val on = connected || i == lit
                    val scale by animateFloatAsState(if (on) 1.6f else 1f, motion.fastSpatialSpec(), label = "dot-scale")
                    val color by animateColorAsState(if (on) colors.primary else colors.outlineVariant, motion.fastEffectsSpec(), label = "dot-color")
                    Box(Modifier.size(Dimens.sm).graphicsLayer { scaleX = scale; scaleY = scale }.background(color, CircleShape))
                }
                ShapeIcon(Icons.Rounded.Computer, MaterialShapes.Cookie9Sided, colors.tertiaryContainer, colors.onTertiaryContainer, size = Dimens.xxxl + Dimens.sm)
            }
            steps.forEachIndexed { index, step ->
                val selected = !connected && index == current
                val badge by animateColorAsState(if (selected || connected) colors.primary else colors.surfaceContainerHighest, motion.defaultEffectsSpec(), label = "badge")
                val onBadge by animateColorAsState(if (selected || connected) colors.onPrimary else colors.onSurfaceVariant, motion.defaultEffectsSpec(), label = "on-badge")
                val text by animateColorAsState(if (selected) colors.onSurface else colors.onSurfaceVariant, motion.defaultEffectsSpec(), label = "text")
                val scale by animateFloatAsState(if (selected) 1.15f else 1f, motion.fastSpatialSpec(), label = "badge-scale")
                Row(horizontalArrangement = Arrangement.spacedBy(Dimens.md)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(Dimens.xl + Dimens.xs).graphicsLayer { scaleX = scale; scaleY = scale }.background(badge, CircleShape)
                    ) {
                        if (connected) Icon(Icons.Rounded.Check, null, tint = onBadge, modifier = Modifier.size(Dimens.lg))
                        else Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = onBadge)
                    }
                    Text(step, style = MaterialTheme.typography.bodyMedium, color = text, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
