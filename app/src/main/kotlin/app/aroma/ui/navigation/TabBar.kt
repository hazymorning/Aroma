package app.aroma.ui.navigation

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PointerTint
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

internal val PillWidth = 56.dp
internal val PillHeight = 32.dp
private val LabelHeight = 16.dp
internal val TabFaceHeight = PillHeight + Space.s4 + LabelHeight

private val TopSpace = Space.s16
private val BottomSpace = Space.s12
internal val TabBarHeight = TopSpace + TabFaceHeight + BottomSpace

@Composable
internal fun TabBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    navigationInset: Dp,
    raised: () -> Boolean,
    modifier: Modifier = Modifier,
    onReselect: (Tab) -> Unit = {},
) {
    val lifted = animateFloatAsState(if (raised()) 1f else 0f, Motion.edge(), label = "navShadow")
    Box(
        modifier
            .fillMaxWidth()
            .layeredShadow(AromaTheme.shadows.bottomBar, alpha = { lifted.value })
            .background(AromaTheme.colors.bar)
            .padding(bottom = navigationInset),
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier
                .widthIn(max = ReadingWidth)
                .fillMaxWidth()
                .height(TabBarHeight)
                .tabPill(selected) { place ->
                    val fromLeft = if (layoutDirection == LayoutDirection.Rtl) Tab.entries.lastIndex - place else place
                    Offset(size.width / Tab.entries.size * (fromLeft + 0.5f) - PillWidth.toPx() / 2, TopSpace.toPx())
                }.selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEach { tab ->
                TabItem(
                    tab = tab,
                    selected = tab == selected,
                    onSelect = onSelect,
                    onReselect = onReselect,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(top = TopSpace),
                )
            }
        }
    }
}

@Composable
internal fun Modifier.tabPill(selected: Tab, at: DrawScope.(place: Float) -> Offset): Modifier {
    val color = AromaTheme.colors.accentSoft
    val place by animateFloatAsState(Tab.entries.indexOf(selected).toFloat(), Motion.state(), label = "tabPill")
    return drawBehind {
        val pill = Size(PillWidth.toPx(), PillHeight.toPx())
        drawRoundRect(color, at(place), pill, CornerRadius(pill.height / 2))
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
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab) {
                if (selected) {
                    onReselect(tab)
                } else {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelect(tab)
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(PillWidth, PillHeight).clip(CircleShape).indication(interaction, PointerTint),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(selected, animationSpec = Motion.state(), label = "navGlyph") { on ->
                DecorativeIcon(if (on) tab.selectedIcon else tab.icon, ink, size = Glyph.nav)
            }
        }
        Spacer(Modifier.height(Space.s4))
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_LABEL_SCALE))) {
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

private const val MAX_LABEL_SCALE = 1.3f
