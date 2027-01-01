package app.aroma.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.PressTintOnButton
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

@Composable
internal fun choosing(selectedIndex: Int, onSelect: (Int) -> Unit): (Int) -> Unit {
    val haptics = LocalHapticFeedback.current
    return { index ->
        if (index != selectedIndex) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onSelect(index)
        }
    }
}

/** One of any number that can be chosen. */
@Composable
fun Segment(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Pill(text, selected, Role.Checkbox, onClick, modifier)

/** Quiet until it is chosen, then in the colour of the buttons. */
@Composable
internal fun Pill(
    text: String,
    selected: Boolean,
    role: Role,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val fill by animateFloatAsState(if (selected) 1f else 0f, Motion.state(), label = "pill")
    val interaction = remember { MutableInteractionSource() }
    val tap = Modifier.selectable(selected, interaction, indication = null, role = role, onClick = onClick)
    PillFrame(interaction, if (selected) PressTintOnButton else PressTint, { fill }, modifier.then(tap)) {
        Text(text, AromaTheme.type.label, color = lerp(colors.ink, colors.onButton, fill), maxLines = 1)
    }
}

/** One choice that was made elsewhere, filled as it is there. A tap takes it back. */
@Composable
internal fun ChosenPill(text: String, onRemove: () -> Unit, removeLabel: String, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val tap = Modifier.clickable(interaction, null, role = Role.Button, onClickLabel = removeLabel, onClick = onRemove)
    PillFrame(interaction, PressTintOnButton, { 1f }, modifier.then(tap), end = Space.s12) {
        Text(text, AromaTheme.type.label, Modifier.weight(1f, fill = false), colors.onButton, maxLines = 1)
        DecorativeIcon(R.drawable.ic_close, colors.onButton, size = Glyph.meta)
    }
}

/** Shows what is chosen. A tap opens what else there is. */
@Composable
internal fun OpeningPill(text: String, open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.state(), label = "pillChevron")
    val label = stringResource(R.string.action_change)
    val tap = Modifier.clickable(interaction, null, role = Role.Button, onClickLabel = label, onClick = onClick)
    PillFrame(interaction, PressTint, { 0f }, modifier.then(tap), end = Space.s12) {
        Text(text, AromaTheme.type.label, Modifier.weight(1f, fill = false), maxLines = 1)
        DecorativeIcon(R.drawable.ic_expand_more, AromaTheme.colors.inkSecondary, Modifier.rotate(turn), size = Glyph.meta)
    }
}

@Composable
private fun PillFrame(
    interaction: InteractionSource,
    press: IndicationNodeFactory,
    fill: () -> Float,
    modifier: Modifier = Modifier,
    end: Dp = PillPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val button = AromaTheme.colors.button
    Box(modifier.height(TouchTarget), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .height(PillHeight)
                .surface(CircleShape, lit = { 1f - fill() })
                .drawBehind { drawRect(button, alpha = fill()) }
                .indication(interaction, press)
                .padding(start = PillPadding, end = end),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
            content = content,
        )
    }
}

internal val PillHeight = 40.dp
internal val PillPadding = 17.dp

/** How far a pill's touch target reaches beyond it, above and below. */
internal val PillReach: Dp = (TouchTarget - PillHeight) / 2

@Composable
fun Pills(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier.padding(horizontal = PageMargin).pillBounds(),
        horizontalArrangement = Arrangement.spacedBy(PillGap),
        content = content,
    )
}

private fun Modifier.pillBounds(): Modifier =
    layout { measurable, constraints ->
        val inset = PillReach.roundToPx()
        val placeable = measurable.measure(constraints.offset(vertical = 2 * inset))
        layout(placeable.width, (placeable.height - 2 * inset).coerceAtLeast(0)) { placeable.place(0, -inset) }
    }

val PillGap: Dp = Space.s8

@Composable
fun ChoicePills(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val choose = choosing(selectedIndex, onSelect)
    Pills(modifier.selectableGroup()) {
        options.forEachIndexed { index, option -> Pill(option, index == selectedIndex, Role.RadioButton, { choose(index) }) }
    }
}
