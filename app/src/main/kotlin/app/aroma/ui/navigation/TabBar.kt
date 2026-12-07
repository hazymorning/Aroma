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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.PointerTint
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

/** The selection pill behind the selected icon. */
internal val PillWidth = 56.dp
internal val PillHeight = 32.dp

/** A name's line at 100 % font size; at up to 130 % it grows into the space below. */
private val LabelHeight = 16.dp

/** A tab's pill, a gap and its name, as the bar and the rail stack them. */
internal val TabFaceHeight = PillHeight + Space.s4 + LabelHeight

private val TopSpace = Space.s16

/** Under the label; the system navigation inset adds its own space below. */
private val BottomSpace = Space.s12

/** Excludes the system navigation inset, which the bar's background also covers. */
internal val TabBarHeight = TopSpace + TabFaceHeight + BottomSpace

/**
 * The background extends behind the system navigation, whose height is [navigationInset]. The shadow shows while
 * the page is [raised] above content beneath the bar. [onReselect] fires when the selected tab is tapped again.
 */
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
                    Offset(size.width / Tab.entries.size * (place + 0.5f) - PillWidth.toPx() / 2, TopSpace.toPx())
                }.selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEach { tab ->
                TabItem(
                    tab = tab,
                    selected = tab == selected,
                    onSelect = onSelect,
                    onReselect = onReselect,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(top = TopSpace),
                )
            }
        }
    }
}

/**
 * The pill behind the [selected] tab's icon, which glides from tab to tab. [at] gives its top left for a place in the
 * tabs' order, which falls between two tabs while it glides.
 */
@Composable
internal fun Modifier.tabPill(selected: Tab, at: DrawScope.(place: Float) -> Offset): Modifier {
    val color = AromaTheme.colors.accentSoft
    val place by animateFloatAsState(Tab.entries.indexOf(selected).toFloat(), Motion.state(), label = "tabPill")
    return drawBehind {
        val pill = Size(PillWidth.toPx(), PillHeight.toPx())
        drawRoundRect(color, at(place), pill, CornerRadius(pill.height / 2))
    }
}

/** One tab, its whole area a target: a tap on another tab moves there with a tick, a tap on the selected one [onReselect]s it. */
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
        // A pointer or the keyboard's focus shows on the pill, where the chosen tab is marked.
        Box(
            Modifier
                .size(PillWidth, PillHeight)
                .clip(CircleShape)
                .indication(interaction, PointerTint),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(selected, animationSpec = Motion.state(), label = "navGlyph") { on ->
                Icon(
                    painterResource(if (on) tab.selectedIcon else tab.icon),
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(Glyph.nav),
                )
            }
        }
        Spacer(Modifier.height(Space.s4))
        // Font scale capped at 130 %, so all four labels still fit the bar's width and the rail's.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(MAX_LABEL_SCALE))) {
            Text(
                text = stringResource(tab.label),
                style = if (selected) AromaTheme.type.navSelected else AromaTheme.type.nav,
                color = ink,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private const val MAX_LABEL_SCALE = 1.3f
