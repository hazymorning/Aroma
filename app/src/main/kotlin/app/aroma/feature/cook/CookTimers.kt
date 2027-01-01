package app.aroma.feature.cook

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aroma.R
import app.aroma.data.formatDuration
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.fittedStyle
import app.aroma.ui.components.formatClock
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.surface
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space

@Immutable
data class CookTimerUi(
    val id: Long,
    /** The step it was started on, counted from 0, and the seconds that were asked for there. */
    val step: Int,
    val asked: Int,
    val label: String,
    val remainingSeconds: Long,
    val isRunning: Boolean,
    val totalSeconds: Long,
) {
    val isFinished: Boolean get() = remainingSeconds <= 0

    val left: Float get() = if (totalSeconds > 0) (remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f) else 0f
}

/**
 * Where the clocks stand. The first of a step is a dial on its page, if there are [dials] and the words leave room for one. All
 * others have rows below the pages, so that each is in view wherever a page is scrolled to. The pages and the rows share the
 * [height]. Without one the clocks stand beside the pages.
 */
@Stable
internal class Clocks(
    private val timers: () -> List<CookTimerUi>,
    val dials: Boolean = false,
    private val height: Dp? = null,
    private val largeLetters: Boolean = false,
) {
    private val crowded = mutableStateSetOf<Int>()

    val besidePages: Boolean get() = height == null

    /** As high as a row gets. */
    val oneRow: Dp = if (largeLetters) LargeRowHeight else FinishedRowHeight

    /** However many clocks run, the step keeps most of the height. */
    val mostRows: Dp = maxOf(oneRow, (height ?: 0.dp) * MOST_ROWS)

    fun of(step: Int): List<CookTimerUi> = timers().filter { it.step == step }

    fun inRows(page: Int): List<CookTimerUi> {
        val dial = of(page).firstOrNull()?.takeIf { dials && page !in crowded }
        return timers().filter { it.id != dial?.id }
    }

    /** How high the page of a [step] is without its own first clock, so that nothing on it changes when that is started. */
    fun pageHeight(step: Int): Dp? {
        val own = of(step).firstOrNull()
        val others = timers().filter { it.id != own?.id }.fold(0.dp) { rows, timer -> rows + timer.rowHeight(largeLetters) }
        return height?.minus(minOf(others, mostRows))
    }

    fun roomForDial(step: Int, fits: Boolean) {
        if (fits) crowded -= step else crowded += step
    }
}

private const val MOST_ROWS = 0.46f

private fun CookTimerUi.rowHeight(largeLetters: Boolean): Dp =
    if (largeLetters) {
        LargeRowHeight
    } else if (isFinished) {
        FinishedRowHeight
    } else {
        TimerRowHeight
    }

/** From here on a row has the time below the name, as both need its whole width. */
@Composable
@ReadOnlyComposable
internal fun timersInLargeLetters(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** The [timers] as dials, one below the other and each with the [air] around it. */
@Composable
internal fun TimerDials(timers: List<CookTimerUi>, actions: CookActions, size: Dp, air: PaddingValues) {
    val each = if (timers.size > 1) minOf(size, SmallDial) else size
    RowsInMotion(timers, key = { it.id }, modifier = Modifier.fillMaxWidth()) { timer ->
        TimerDial(timer, each, actions, Modifier.fillMaxWidth().padding(air))
    }
}

/** A kitchen clock that can be read from across the room. The whole face stops it and lets it go on. */
@Composable
private fun TimerDial(timer: CookTimerUi, size: Dp, actions: CookActions, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val interaction = remember { MutableInteractionSource() }
        val label =
            stringResource(
                when {
                    timer.isFinished -> R.string.cook_timer_stop
                    timer.isRunning -> R.string.cook_timer_pause
                    else -> R.string.cook_timer_resume
                },
            )
        Box(
            Modifier
                .pressScale(interaction)
                .size(size)
                .dialFace(timer)
                .clip(CircleShape)
                .clickable(interactionSource = interaction, indication = PressTint, role = Role.Button, onClickLabel = label) {
                    if (timer.isFinished) actions.onDismissTimer(timer.id) else actions.onToggleTimer(timer.id)
                },
            contentAlignment = Alignment.Center,
        ) { DialWords(timer, size) }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s8), modifier = Modifier.padding(top = DialToButtons)) {
            SecondaryButton(
                text = stringResource(R.string.cook_timer_minute),
                onClick = { actions.onAddMinute(timer.id) },
                spoken = stringResource(R.string.cook_timer_minute_more),
            )
            SecondaryButton(stringResource(R.string.cook_timer_end), { actions.onDismissTimer(timer.id) })
        }
    }
}

internal val DialToButtons = Space.s16

@Composable
private fun DialWords(timer: CookTimerUi, size: Dp) {
    val colors = AromaTheme.colors
    val ink = if (timer.isFinished) colors.background else colors.ink
    val soft = if (timer.isFinished) ink else colors.inkSecondary
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = timer.label,
            style = AromaTheme.type.label,
            color = soft,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.widthIn(max = size * NAME_ROOM),
        )
        TimerTime(timer, ink, size * TIME_ROOM, figures(DialFigures.map { size * it }))
        DecorativeIcon(
            when {
                timer.isFinished -> R.drawable.ic_check
                timer.isRunning -> R.drawable.ic_pause
                else -> R.drawable.ic_play_arrow
            },
            soft,
            Modifier.padding(top = Space.s4),
            size = Glyph.nav,
        )
    }
}

@Composable
private fun figures(sizes: List<Dp>): List<TextStyle> {
    val figures = AromaTheme.type.numeralLarge
    return remember(figures, sizes) { sizes.map { figures.copy(fontSize = it.value.sp, lineHeight = (it.value * FIGURE_LINE).sp) } }
}

/** As large as it fits into [room]. The figures keep their size while they count, as every one of them has the same width. */
@Composable
internal fun TimerTime(timer: CookTimerUi, color: Color, room: Dp, styles: List<TextStyle>) {
    val resources = LocalResources.current
    val time = if (timer.isFinished) stringResource(R.string.action_done) else formatClock(timer.remainingSeconds)
    val spoken = if (timer.isFinished) time else resources.formatDuration(timer.remainingSeconds.toInt())
    Text(
        text = time,
        style = fittedStyle(time.replace(Regex("\\d"), "0"), room, Dp.Infinity, styles),
        color = color,
        softWrap = false,
        modifier = Modifier.clearAndSetSemantics { contentDescription = spoken },
    )
}

private const val NAME_ROOM = 0.52f
private const val TIME_ROOM = 0.66f
private const val FIGURE_LINE = 1.08f
private val DialFigures = listOf(0.23f, 0.18f, 0.15f, 0.12f)

/** Sixty strokes around a ring that shows what is left of the time. Once it has rung, the whole face is lit. */
@Composable
private fun Modifier.dialFace(timer: CookTimerUi): Modifier {
    val colors = AromaTheme.colors
    val left by timeLeft(timer)
    val lit by animateColorAsState(if (timer.isRunning) colors.accent else colors.inkSecondary, Motion.state(), label = "timerArc")
    val rung by animateFloatAsState(if (timer.isFinished) 1f else 0f, Motion.state(), label = "timerRung")
    return drawBehind {
        strokes(colors.ink)
        val face = size.minDimension
        val radius = face * ARC_RADIUS
        val stroke = face * ARC
        val corner = Offset(center.x - radius, center.y - radius)
        if (rung > 0f) drawCircle(colors.accent, radius = radius + stroke / 2, alpha = rung)
        if (rung < 1f) {
            drawCircle(colors.raised, radius = radius, style = Stroke(stroke), alpha = 1f - rung)
            drawArc(
                color = lit,
                startAngle = -90f,
                sweepAngle = 360f * left,
                useCenter = false,
                topLeft = corner,
                size = Size(radius * 2, radius * 2),
                alpha = 1f - rung,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

private fun DrawScope.strokes(color: Color) {
    val face = size.minDimension
    val top = center.y - face / 2
    repeat(STROKES) { stroke ->
        val hour = stroke % STROKES_PER_HOUR == 0
        val from = top + face * if (hour) LONG_FROM else SHORT_FROM
        rotate(360f / STROKES * stroke) {
            drawLine(
                color,
                Offset(center.x, from),
                Offset(center.x, top + face * STROKE_TO),
                strokeWidth = (if (hour) 2.dp else 1.2.dp).toPx(),
                cap = StrokeCap.Round,
                alpha = if (hour) LONG_ALPHA else SHORT_ALPHA,
            )
        }
    }
}

private val SmallDial = 184.dp
private const val STROKES = 60
private const val STROKES_PER_HOUR = 5
private const val LONG_FROM = 0.008f
private const val SHORT_FROM = 0.022f
private const val STROKE_TO = 0.052f
private const val LONG_ALPHA = 0.55f
private const val SHORT_ALPHA = 0.26f
private const val ARC_RADIUS = 0.415f
private const val ARC = 0.032f

@Composable
private fun timeLeft(timer: CookTimerUi): State<Float> =
    animateFloatAsState(timer.left, if (timer.isRunning) tween(SECOND, easing = LinearEasing) else Motion.state(), label = "timerLeft")

private const val SECOND = 1000

/** The [timers] on small surfaces above the buttons. A tap leads to the step. */
@Composable
internal fun TimerRows(timers: List<CookTimerUi>, actions: CookActions, onOpen: (step: Int) -> Unit, modifier: Modifier = Modifier) {
    RowsInMotion(timers, key = { it.id }, modifier = modifier.fillMaxWidth()) { timer -> TimerRow(timer, actions, onOpen) }
}

@Composable
private fun TimerRow(timer: CookTimerUi, actions: CookActions, onOpen: (step: Int) -> Unit) {
    val colors = AromaTheme.colors
    val finished = timer.isFinished
    val low = LocalWindowLayout.current.shortHeight
    val large = timersInLargeLetters()
    val endsInWords = finished && !large
    val ink by animateColorAsState(if (finished) colors.background else colors.ink, Motion.state(), label = "timerInk")
    val lit by animateFloatAsState(if (finished) 1f else 0f, Motion.state(), label = "timerLit")
    val open = stringResource(R.string.cook_timer_open, timer.step + 1)
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .inViewOnceRung(finished)
            .padding(start = PageMargin, end = PageMargin, bottom = RowGap)
            .pressScale(interaction)
            .surface(AromaTheme.shapes.menu)
            .drawBehind { if (lit > 0f) drawRect(colors.accent, alpha = lit) }
            .clickable(interaction, PressTint, role = Role.Button, onClickLabel = open) { onOpen(timer.step) }
            .heightIn(min = timer.rowHeight(large) - RowGap)
            .padding(start = Space.s16, end = if (endsInWords) Space.s12 else Space.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!low) SmallDialFace(timer, Modifier.padding(end = Space.s16))
        Column(Modifier.weight(1f)) {
            Text(timer.label, AromaTheme.type.label, color = ink, maxLines = if (finished || large) 1 else 2)
            if (finished) {
                Text(stringResource(R.string.action_done), AromaTheme.type.numeralSmall, color = ink)
            } else if (large) {
                TimerTime(timer, ink, RowTimeRoom, figures(RowFigures))
            }
        }
        Spacer(Modifier.width(Space.s12))
        if (endsInWords) {
            PrimaryButton(stringResource(R.string.cook_timer_end), { actions.onDismissTimer(timer.id) }, compact = true)
            return@Row
        }
        if (!large) {
            TimerTime(timer, ink, RowTimeRoom, figures(RowFigures))
            Spacer(Modifier.width(Space.s4))
        }
        // While the timer runs, its name takes this room. The other sign stays where it was tapped.
        if (!finished && (low || !timer.isRunning)) {
            IconButton(R.drawable.ic_close, stringResource(R.string.cook_timer_stop), { actions.onDismissTimer(timer.id) })
        }
        TimerSign(timer, actions, ink)
    }
}

@Composable
private fun TimerSign(timer: CookTimerUi, actions: CookActions, ink: Color) {
    val (sign, words) =
        when {
            timer.isFinished -> R.drawable.ic_check to R.string.cook_timer_stop
            timer.isRunning -> R.drawable.ic_pause to R.string.cook_timer_pause
            else -> R.drawable.ic_play_arrow to R.string.cook_timer_resume
        }
    IconButton(
        icon = sign,
        contentDescription = stringResource(words),
        onClick = { if (timer.isFinished) actions.onDismissTimer(timer.id) else actions.onToggleTimer(timer.id) },
        tint = ink,
    )
}

/** Several rows may have to be scrolled. */
@Composable
private fun Modifier.inViewOnceRung(rung: Boolean): Modifier {
    val row = remember { BringIntoViewRequester() }
    LaunchedEffect(rung) {
        if (!rung) return@LaunchedEffect
        withFrameNanos {}
        row.bringIntoView()
    }
    return bringIntoViewRequester(row)
}

private val TimerRowHeight = 72.dp
private val FinishedRowHeight = 80.dp
private val LargeRowHeight = 116.dp
private val RowGap = Space.s8
private val RowTimeRoom = 112.dp
private val RowFigures = listOf(28.dp, 24.dp)

@Composable
private fun SmallDialFace(timer: CookTimerUi, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val left by timeLeft(timer)
    val lit by animateColorAsState(if (timer.isRunning) colors.accent else colors.inkSecondary, Motion.state(), label = "timerArc")
    Spacer(
        modifier.size(SmallFace).drawBehind {
            val stroke = SmallStroke.toPx()
            val radius = (size.minDimension - stroke) / 2
            if (timer.isFinished) {
                drawCircle(colors.background, radius, style = Stroke(stroke))
                return@drawBehind
            }
            drawCircle(colors.raised, radius, style = Stroke(stroke))
            val corner = Offset(stroke / 2, stroke / 2)
            drawArc(lit, -90f, 360f * left, false, corner, Size(radius * 2, radius * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        },
    )
}

private val SmallFace = 28.dp
private val SmallStroke = 4.dp

/** Why a timer may not ring as it should. */
enum class AlarmHint(
    @param:StringRes val words: Int,
) {
    Silent(R.string.cook_silent_hint),
    Late(R.string.cook_exact_alarm_hint),
}

@Composable
internal fun AlarmHintNote(hint: AlarmHint?, onAllow: (AlarmHint) -> Unit) {
    var last by remember { mutableStateOf(hint) }
    if (hint != null) last = hint
    AnimatedVisibility(visible = hint != null, enter = RoomOpens, exit = RoomCloses) {
        val shown = last ?: return@AnimatedVisibility
        EmptyState(
            text = stringResource(shown.words),
            actionLabel = stringResource(R.string.cook_exact_alarm_allow),
            onAction = { onAllow(shown) },
            modifier = Modifier.padding(bottom = Space.s20),
        )
    }
}
