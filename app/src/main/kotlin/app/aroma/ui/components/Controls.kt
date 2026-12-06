package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.tabular
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

/** Minus, value and plus on one pill, e.g. for servings. */
@Composable
fun Stepper(
    label: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier,
    canDecrease: Boolean = true,
    canIncrease: Boolean = true,
) {
    val fill = AromaTheme.tonalFill
    Row(
        modifier =
            modifier
                .height(TouchTarget)
                .drawBehind {
                    val height = StepperHeight.toPx()
                    drawRoundRect(fill, Offset(0f, (size.height - height) / 2), Size(size.width, height), CornerRadius(height / 2))
                },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepperSign(R.drawable.ic_remove, stringResource(R.string.action_decrease), onDecrease, canDecrease)
        Box(Modifier.widthIn(min = StepperValueWidth), contentAlignment = Alignment.Center) {
            RollingText(label, style = AromaTheme.type.label.tabular())
        }
        StepperSign(R.drawable.ic_add, stringResource(R.string.action_increase), onIncrease, canIncrease)
    }
}

@Composable
private fun StepperSign(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean,
) {
    val shown by animateFloatAsState(if (enabled) 1f else DISABLED_CONTROL, Motion.state(), label = "stepperSign")
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(TouchTarget)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(StepperHeight)
                .clip(CircleShape)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = description,
                tint = AromaTheme.colors.ink,
                modifier =
                    Modifier
                        .size(Glyph.control)
                        .graphicsLayer { alpha = shown },
            )
        }
    }
}

/** Alpha of a stepper sign at its limit. */
private const val DISABLED_CONTROL = 0.38f

private val StepperHeight = 40.dp

/** Fits "12 Portionen", so the pill keeps its width as the value changes. */
private val StepperValueWidth = 64.dp

/** Single-choice row whose pill slides to the selection and scrolls it fully into view. */
@Composable
fun SelectionRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: Dp = PageMargin,
) {
    val haptics = LocalHapticFeedback.current
    val positions = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val chosen = positions[selectedIndex]
    val left = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    val scroll = rememberScrollState()
    val margin = with(LocalDensity.current) { contentPadding.toPx() }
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
        // Bring the choice into view with the margin on both sides, as far as scrolling allows.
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
                .sideFades(scroll, contentPadding)
                .horizontalScroll(scroll)
                .padding(horizontal = contentPadding)
                .drawBehind {
                    if (chosen != null && width.value > 0f) {
                        val height = SegmentHeight.toPx()
                        drawRoundRect(
                            pill,
                            Offset(left.value, (size.height - height) / 2),
                            Size(width.value, height),
                            CornerRadius(height / 2),
                        )
                    }
                }.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(SegmentGap),
    ) {
        options.forEachIndexed { index, option ->
            SegmentWord(
                text = option,
                selected = index == selectedIndex,
                onClick = {
                    if (index != selectedIndex) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(index)
                    }
                },
                modifier = Modifier.onPlaced { positions[index] = it.positionInParent().x to it.size.width.toFloat() },
            )
        }
    }
}

/** Fades edges that have more content beyond, ramping with scroll so the ends stay sharp. */
fun Modifier.sideFades(scroll: ScrollState, width: Dp = PageMargin): Modifier =
    sideFades(width, before = { scroll.value.toFloat() }, beyond = { (scroll.maxValue - scroll.value).toFloat() })

fun Modifier.sideFades(list: LazyListState, width: Dp = PageMargin): Modifier =
    sideFades(
        width,
        before = { if (list.firstVisibleItemIndex > 0) Float.MAX_VALUE else list.firstVisibleItemScrollOffset.toFloat() },
        beyond = {
            val info = list.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            when {
                last == null -> 0f
                last.index < info.totalItemsCount - 1 -> Float.MAX_VALUE
                else -> (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat()
            }
        },
    )

private fun Modifier.sideFades(width: Dp, before: () -> Float, beyond: () -> Float): Modifier =
    graphicsLayer {
        // DstOut needs an offscreen layer; use one only while there is something to fade.
        compositingStrategy = if (before() > 0f || beyond() > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithCache {
        val fade = width.toPx().coerceAtMost(size.width / 2)
        val start = Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = fade)
        val end = Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = size.width - fade, endX = size.width)
        val band = Size(fade, size.height)
        onDrawWithContent {
            drawContent()
            if (fade <= 0f) return@onDrawWithContent
            val starting = (before() / fade).coerceIn(0f, 1f)
            val ending = (beyond() / fade).coerceIn(0f, 1f)
            if (starting > 0f) drawRect(start, size = band, alpha = starting, blendMode = BlendMode.DstOut)
            if (ending > 0f) drawRect(end, Offset(size.width - fade, 0f), band, alpha = ending, blendMode = BlendMode.DstOut)
        }
    }

/** Multi-select chip; [filled] ones look tappable on a page and add a check so colour is not the only cue. */
@Composable
fun Segment(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
) {
    val ground =
        when {
            selected -> AromaTheme.colors.accentSoft
            filled -> AromaTheme.tonalFill
            else -> Color.Transparent
        }
    val pill by animateColorAsState(ground, Motion.state(), label = "segment")
    SegmentWord(text, selected, onClick, modifier, pill, filled)
}

@Composable
private fun SegmentWord(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pill: Color = Color.Transparent,
    filled: Boolean = false,
) {
    val colors = AromaTheme.colors
    val color by animateColorAsState(if (selected || filled) colors.ink else colors.inkSecondary, Motion.state(), label = "segmentText")
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .height(TouchTarget)
                .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .height(SegmentHeight)
                .clip(CircleShape)
                .background(pill)
                .indication(interaction, PressTint)
                .padding(horizontal = SegmentPadding),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (filled) {
                    AnimatedVisibility(
                        visible = selected,
                        enter = expandHorizontally(Motion.state()) + fadeIn(Motion.state()),
                        exit = fadeOut(Motion.edge()) + shrinkHorizontally(Motion.state()),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                tint = colors.ink,
                                modifier = Modifier.size(Glyph.meta),
                            )
                            Spacer(Modifier.width(Space.s4))
                        }
                    }
                }
                Text(text, style = AromaTheme.type.label, color = color, maxLines = 1)
            }
        }
    }
}

private val SegmentHeight = 36.dp
private val SegmentPadding = Space.s12

/** Keeps adjacent selected pills from touching. */
val SegmentGap: Dp = Space.s4

/** Filled pills that wrap within the page margins, so every choice stays in sight. */
@Composable
fun Pills(modifier: Modifier = Modifier, content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(
        modifier
            .padding(horizontal = PageMargin)
            .pillBounds(),
        horizontalArrangement = Arrangement.spacedBy(PillGap),
        content = content,
    )
}

/**
 * Bounds that end where the first and last rows of pills do, so space around them is measured from what is seen.
 * Their touch targets reach [PillInset] beyond, into that space.
 */
private fun Modifier.pillBounds(): Modifier =
    layout { measurable, constraints ->
        val inset = PillInset.roundToPx()
        val placeable = measurable.measure(constraints.offset(vertical = 2 * inset))
        layout(placeable.width, (placeable.height - 2 * inset).coerceAtLeast(0)) { placeable.place(0, -inset) }
    }

/** One choice among [options], as [Pills]. */
@Composable
fun ChoicePills(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    Pills(modifier.selectableGroup()) {
        options.forEachIndexed { index, option ->
            Segment(
                text = option,
                selected = index == selectedIndex,
                onClick = {
                    if (index != selectedIndex) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(index)
                    }
                },
                filled = true,
            )
        }
    }
}

/** Between filled pills, as between the words offered in the pantry. */
val PillGap: Dp = Space.s8

/** How far a pill's touch target reaches above and below the pill. */
private val PillInset: Dp = (TouchTarget - SegmentHeight) / 2

/** Checklist tick. Not clickable itself: the enclosing row takes the tap and gives the haptic. */
@Composable
fun CheckCircle(checked: Boolean, modifier: Modifier = Modifier, size: Dp = CheckSize) {
    val fill = remember { Animatable(if (checked) 1f else 0f) }
    val draw = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        if (checked) {
            launch { fill.animateTo(1f, Motion.edge()) }
            // Re-checked mid fade-out, the check was never cleared and stays drawn.
            if (draw.value < 1f) draw.animateTo(1f, tween(Motion.STATE, delayMillis = Motion.EDGE, easing = Motion.Decelerate))
        } else {
            fill.animateTo(0f, Motion.edge())
            draw.snapTo(0f)
        }
    }
    val colors = AromaTheme.colors
    val ground = AromaTheme.tonalFill
    Spacer(
        modifier
            .size(size)
            .drawWithCache {
                val radius = this.size.minDimension / 2
                val ring = CheckRing.toPx()
                val ringStroke = Stroke(ring)
                val checkStroke = Stroke(width = CheckStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val w = this.size.width
                val h = this.size.height
                val check =
                    PathMeasure().apply {
                        setPath(
                            Path().apply {
                                moveTo(0.29f * w, 0.52f * h)
                                lineTo(0.44f * w, 0.66f * h)
                                lineTo(0.71f * w, 0.37f * h)
                            },
                            false,
                        )
                    }
                val drawn = Path()
                onDrawBehind {
                    val filled = fill.value
                    if (filled < 1f) {
                        drawCircle(ground, radius = radius)
                        drawCircle(colors.inkTertiary.copy(alpha = 1f - filled), radius = radius - ring / 2, style = ringStroke)
                    }
                    if (filled > 0f) drawCircle(colors.accent.copy(alpha = filled), radius = radius)
                    val stroke = draw.value
                    if (stroke > 0f && filled > 0f) {
                        drawn.rewind()
                        check.getSegment(0f, check.length * stroke, drawn, true)
                        drawPath(drawn, colors.onInk.copy(alpha = filled), style = checkStroke)
                    }
                }
            },
    )
}

val CheckSize: Dp = 24.dp
private val CheckRing = 1.5.dp
private val CheckStroke = 1.75.dp

/** Display-only switch; the enclosing row takes the tap. */
@Composable
fun AromaSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val on = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) { on.animateTo(if (checked) 1f else 0f, Motion.state()) }
    Spacer(
        modifier
            .size(SwitchWidth, SwitchHeight)
            .drawBehind {
                val position = on.value
                val height = size.height
                drawRoundRect(lerp(colors.surfacePressed, colors.accent, position), cornerRadius = CornerRadius(height / 2))
                val knob = SwitchKnob.toPx() / 2
                val inset = height / 2
                drawCircle(
                    color = lerp(colors.inkTertiary, colors.onInk, position),
                    radius = knob,
                    center = Offset(inset + (size.width - 2 * inset) * position, height / 2),
                )
            },
    )
}

/** Unlike Material's switch, the knob is the same size on and off. */
private val SwitchWidth = 52.dp
private val SwitchHeight = 32.dp
private val SwitchKnob = 24.dp

/** Shows [value], or a switch when [checked] is set; [description] spans the full width below. */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    description: String? = null,
    value: String? = null,
    checked: Boolean? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null && checked == null,
    titleColor: Color = AromaTheme.colors.ink,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val haptics = LocalHapticFeedback.current
    val tap =
        when {
            checked != null && onClick != null -> {
                Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = {
                    // Haptic on toggle, matching Android's own switches.
                    haptics.performHapticFeedback(if (checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                    onClick()
                })
            }

            onClick != null -> {
                Modifier.clickable(role = Role.Button, onClick = onClick)
            }

            else -> {
                Modifier
            }
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = SettingsRowHeight)
                .then(tap)
                .padding(horizontal = BoxPadding, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(Modifier.heightIn(min = TitleLine), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        tint = if (titleColor == colors.error) colors.error else colors.inkSecondary,
                        modifier = Modifier.size(Glyph.control),
                    )
                    Spacer(Modifier.width(Space.s16))
                }
                Text(title, style = AromaTheme.type.body, color = titleColor, modifier = Modifier.weight(1f))
                if (value != null) {
                    // Capped so a long value, such as an address, is ellipsized instead of squeezing the title.
                    Spacer(Modifier.width(Space.s16))
                    Text(
                        value,
                        style = AromaTheme.type.meta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = ValueWidth),
                    )
                }
                when {
                    checked != null -> {
                        Spacer(Modifier.width(Space.s16))
                        AromaSwitch(checked = checked)
                    }

                    chevron && trailing == null -> {
                        Spacer(Modifier.width(Space.s4))
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(Glyph.control),
                        )
                    }
                }
            }
            if (description != null) {
                Text(
                    description,
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.padding(start = if (icon != null) Glyph.control + Space.s16 else 0.dp),
                )
            }
        }
        if (trailing != null && checked == null) {
            Spacer(Modifier.width(Space.s16))
            trailing()
        }
    }
}

/** Text start of a settings row after its icon; separators between rows start here. */
val SettingsTextEdge: Dp = BoxPadding + Glyph.control + Space.s16

private val SettingsRowHeight = 56.dp

/** Max width of a settings row's value. */
private val ValueWidth = 160.dp

/** As tall as a switch, so descriptions start at the same height in every row. */
private val TitleLine = 32.dp

/** Read-only without [onRate]; with [clearable], tapping the current star reports 0. */
@Composable
fun RatingStars(
    rating: Double?,
    modifier: Modifier = Modifier,
    starSize: Dp = StarSize,
    onRate: ((Int) -> Unit)? = null,
    clearable: Boolean = false,
) {
    if (onRate == null) {
        Stars(rating, starSize, onRate = null, target = 0.dp, clearable = false, modifier)
        return
    }
    BoxWithConstraints(modifier) {
        val target = if (constraints.hasBoundedWidth) minOf(TouchTarget, maxWidth / 5).coerceAtLeast(starSize) else TouchTarget
        Stars(rating, starSize, onRate, target, clearable)
    }
}

@Composable
private fun Stars(
    rating: Double?,
    starSize: Dp,
    onRate: ((Int) -> Unit)?,
    target: Dp,
    clearable: Boolean,
    modifier: Modifier = Modifier,
) {
    val value = rating ?: 0.0
    val description = ratingDescription(rating)
    // Screen readers treat the stars as one choice of five, so only the rated star is selected.
    val chosen = rating?.roundToInt()
    val haptics = LocalHapticFeedback.current
    val colors = AromaTheme.colors
    Row(
        modifier =
            modifier
                .semantics(mergeDescendants = onRate == null) { contentDescription = description }
                .then(if (onRate != null) Modifier.selectableGroup() else Modifier),
        horizontalArrangement = Arrangement.spacedBy(if (onRate != null) 0.dp else StarGap),
    ) {
        for (star in 1..5) {
            val icon =
                when {
                    value >= star -> R.drawable.ic_star_filled
                    value >= star - 0.5 && floor(value) == (star - 1).toDouble() -> R.drawable.ic_star_half_filled
                    else -> R.drawable.ic_star
                }
            val lit = value >= star - 0.5
            val tint = if (lit) colors.accent else colors.inkTertiary
            if (onRate != null) {
                val clears = clearable && star == chosen
                // Staggered by the tween's delay, not delay(), so the wait disappears with animations off.
                val fill = remember(star) { Animatable(1f) }
                LaunchedEffect(lit) {
                    if (lit) {
                        fill.snapTo(FILL_FROM)
                        fill.animateTo(1f, tween(Motion.EDGE, delayMillis = STAR_STAGGER_MILLIS * (star - 1)))
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .size(target)
                            .selectable(selected = star == chosen, role = Role.RadioButton, onClick = {
                                haptics.performHapticFeedback(if (clears) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
                                onRate(if (clears) 0 else star)
                            }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription =
                            if (clears) stringResource(R.string.rating_remove) else pluralStringResource(R.plurals.rating_set, star, star),
                        tint = tint,
                        modifier =
                            Modifier
                                .size(starSize)
                                .graphicsLayer { alpha = fill.value },
                    )
                }
            } else {
                Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(starSize))
            }
        }
    }
}

/** Screen reader text for a rating, including the unrated case. */
@Composable
@ReadOnlyComposable
fun ratingDescription(rating: Double?): String =
    if (rating == null) stringResource(R.string.rating_none) else stringResource(R.string.rating_description, rating)

val StarSize: Dp = 14.dp
private val StarGap = 2.dp

/** Alpha a star fills in from. */
private const val FILL_FROM = 0.4f
private const val STAR_STAGGER_MILLIS = 50

/** Row offset that puts the first star's glyph, centred in a 48 dp target, on the edge. */
fun ratingTouchInset(starSize: Dp): Dp = (TouchTarget - starSize) / 2
