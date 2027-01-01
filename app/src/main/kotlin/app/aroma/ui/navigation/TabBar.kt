package app.aroma.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.Text
import app.aroma.ui.components.barLift
import app.aroma.ui.components.glass
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PointerTint
import app.aroma.ui.theme.layeredShadow

internal val TabBarHeight = 70.dp
private val TabBarPadding = 6.dp

/** So far a label stays away from the round ends of its tab. */
private val LabelMargin = 6.dp

/** Glass that floats over the page. A lighter pill lies under the tab that is open and slides to the next one. */
@Composable
internal fun TabBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, onReselect: (Tab) -> Unit = {}) {
    val colors = AromaTheme.colors
    val at by animateFloatAsState(selected.ordinal.toFloat(), spring(PILL_DAMPING, Motion.STIFFNESS_STATE), label = "tabPill")
    Row(
        modifier
            .padding(start = BarMargin, end = BarMargin, bottom = barLift())
            .widthIn(max = WidestBar)
            .fillMaxWidth()
            .height(TabBarHeight)
            .layeredShadow(AromaTheme.shadows.bar, CircleShape)
            .glass()
            .padding(TabBarPadding)
            .drawBehind {
                val tab = size.width / Tab.entries.size
                val start = if (layoutDirection == LayoutDirection.Rtl) size.width - tab * (at + 1) else tab * at
                drawRoundRect(colors.raised, Offset(start, 0f), Size(tab, size.height), CornerRadius(size.height / 2))
            }.selectableGroup(),
    ) {
        Tab.entries.forEach { tab ->
            TabItem(tab, tab == selected, onSelect, onReselect, Modifier.weight(1f).fillMaxHeight().clip(CircleShape))
        }
    }
}

@Composable
internal fun TabItem(
    tab: Tab,
    selected: Boolean,
    onSelect: (Tab) -> Unit,
    onReselect: (Tab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val haptics = LocalHapticFeedback.current
    val ink by animateColorAsState(if (selected) colors.ink else colors.inkSecondary, Motion.state(), label = "navInk")
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .selectable(selected = selected, interactionSource = interaction, indication = PointerTint, role = Role.Tab) {
                if (selected) {
                    onReselect(tab)
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(tab)
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        DecorativeIcon(tab.icon, ink, size = Glyph.nav)
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, labelScale(maxWidth - LabelMargin * 2))) {
                Text(
                    text = stringResource(tab.label),
                    style = if (selected) AromaTheme.type.navSelected else AromaTheme.type.nav,
                    color = ink,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(unbounded = true),
                )
            }
        }
    }
}

/** All labels have one size, in which the longest has [room] below its sign. */
@Composable
private fun labelScale(room: Dp): Float {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = AromaTheme.type.navSelected
    val labels = Tab.entries.map { stringResource(it.label) }
    return remember(labels, style, density, room) {
        val widest = labels.maxOf { measurer.measure(it, style, density = Density(density.density)).size.width }
        minOf(density.fontScale, MAX_LABEL_SCALE, with(density) { room.toPx() } / widest)
    }
}

private val WidestBar = 460.dp
private const val PILL_DAMPING = 0.82f
private const val MAX_LABEL_SCALE = 1.2f
