package app.aroma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.approachLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SelectionRow(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val choose = choosing(selectedIndex, onSelect)
    val positions = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val chosen = positions[selectedIndex]
    val left = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    val scroll = rememberScrollState()
    val margin = with(LocalDensity.current) { PageMargin.toPx() }
    LaunchedEffect(chosen) {
        val (x, w) = chosen ?: return@LaunchedEffect
        val first = width.value == 0f
        if (first) {
            left.snapTo(x)
            width.snapTo(w)
        } else {
            launch { left.animateTo(x, Motion.state()) }
            launch { width.animateTo(w, Motion.state()) }
        }
        val inView =
            scroll.value
                .toFloat()
                .coerceAtLeast(x + w + 2 * margin - scroll.viewportSize)
                .coerceAtMost(x)
        val target = inView.roundToInt().coerceIn(0, scroll.maxValue)
        if (target != scroll.value) {
            if (first) scroll.scrollTo(target) else scroll.animateScrollTo(target, Motion.state())
        }
    }
    val pill = AromaTheme.colors.accentSoft
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .sideFades(scroll)
                .horizontalScroll(scroll)
                .padding(horizontal = PageMargin)
                .drawBehind {
                    if (chosen != null && width.value > 0f) {
                        val height = PillHeight.toPx()
                        drawRoundRect(
                            pill,
                            Offset(left.value, (size.height - height) / 2),
                            Size(width.value, height),
                            CornerRadius(height / 2),
                        )
                    }
                }.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
    ) {
        options.forEachIndexed { index, option ->
            PillWord(
                text = option,
                selected = index == selectedIndex,
                role = Role.RadioButton,
                onClick = { choose(index) },
                modifier = Modifier.onPlaced { positions[index] = it.positionInParent().x to it.size.width.toFloat() },
            )
        }
    }
}

@Composable
@ReadOnlyComposable
private fun choosing(selectedIndex: Int, onSelect: (Int) -> Unit): (Int) -> Unit {
    val haptics = LocalHapticFeedback.current
    return { index ->
        if (index != selectedIndex) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onSelect(index)
        }
    }
}

private fun Modifier.sideFades(scroll: ScrollState): Modifier =
    graphicsLayer {
        val fading = scroll.canScrollBackward || scroll.canScrollForward
        compositingStrategy = if (fading) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithCache {
        val fade = PageMargin.toPx().coerceAtMost(size.width / 2)
        val start = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = fade)
        val end = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = size.width - fade, endX = size.width)
        val band = Size(fade, size.height)
        onDrawWithContent {
            drawContent()
            if (fade <= 0f) return@onDrawWithContent
            val starting = (scroll.value / fade).coerceIn(0f, 1f)
            val ending = ((scroll.maxValue - scroll.value) / fade).coerceIn(0f, 1f)
            if (starting > 0f) drawRect(start, size = band, alpha = starting, blendMode = BlendMode.DstOut)
            if (ending > 0f) drawRect(end, Offset(size.width - fade, 0f), band, alpha = ending, blendMode = BlendMode.DstOut)
        }
    }

@Composable
fun Segment(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) =
    Pill(text, selected, Role.Checkbox, onClick, modifier)

@Composable
private fun Pill(
    text: String,
    selected: Boolean,
    role: Role,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ground = if (selected) AromaTheme.colors.accentSoft else AromaTheme.tonalFill
    val pill by animateColorAsState(ground, Motion.state(), label = "pill")
    PillWord(text, selected, role, onClick, modifier, pill)
}

@Composable
private fun PillWord(
    text: String,
    selected: Boolean,
    role: Role,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pill: Color? = null,
) {
    val colors = AromaTheme.colors
    val color by animateColorAsState(if (selected || pill != null) colors.ink else colors.inkSecondary, Motion.state(), label = "pillText")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .height(TouchTarget)
                .selectable(selected = selected, interactionSource = interaction, indication = null, role = role, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(PillHeight)
                .clip(CircleShape)
                .background(pill ?: Color.Transparent)
                .indication(interaction, PressTint)
                .padding(horizontal = Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (pill != null) {
                AnimatedVisibility(
                    visible = selected,
                    enter = expandHorizontally(Motion.state()) + fadeIn(Motion.state()),
                    exit = fadeOut(Motion.edge()) + shrinkHorizontally(Motion.state()),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DecorativeIcon(R.drawable.ic_check, colors.ink, size = Glyph.meta)
                        Spacer(Modifier.width(Space.s4))
                    }
                }
            }
            Text(text, AromaTheme.type.label, Modifier.setForFinalWidth(), color, maxLines = 1)
        }
    }
}

private fun Modifier.setForFinalWidth(): Modifier =
    approachLayout(isMeasurementApproachInProgress = { false }) { measurable, constraints ->
        val text = measurable.measure(lookaheadConstraints)
        layout(constraints.constrainWidth(text.width), text.height) { text.place(0, 0) }
    }

internal val PillHeight = 36.dp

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
        val inset = ((TouchTarget - PillHeight) / 2).roundToPx()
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
