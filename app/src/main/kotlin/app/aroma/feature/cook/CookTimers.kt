package app.aroma.feature.cook

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.figuresCentredInLine
import app.aroma.ui.components.formatClock
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

data class CookTimerUi(
    val id: Long,
    val label: String,
    val remainingSeconds: Long,
    val isRunning: Boolean,
    val totalSeconds: Long,
) {
    val isFinished: Boolean get() = remainingSeconds <= 0

    val left: Float get() = if (totalSeconds > 0) (remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f) else 0f
}

@Composable
internal fun Timers(timers: () -> List<CookTimerUi>, actions: CookActions, modifier: Modifier = Modifier) {
    val shown = timers()
    AnimatedVisibility(visible = shown.isNotEmpty(), enter = RoomOpens, exit = RoomCloses) {
        TonalBox(modifier, contentPadding = PaddingValues()) {
            RowsInMotion(shown.withIndex().toList(), key = { it.value.id }) { (index, timer) ->
                Column {
                    if (index > 0) Separator(start = BoxPadding + Glyph.control + Space.s12)
                    TimerRow(timer, onToggle = { actions.onToggleTimer(timer.id) }, onDismiss = { actions.onDismissTimer(timer.id) })
                }
            }
        }
    }
}

@Composable
private fun TimerRow(timer: CookTimerUi, onToggle: () -> Unit, onDismiss: () -> Unit) {
    val colors = AromaTheme.colors
    val finished = timer.isFinished
    val pulse = if (finished) finishedPulse() else null
    val timeColor by animateColorAsState(
        when {
            finished -> colors.accent
            timer.isRunning -> colors.ink
            else -> colors.inkSecondary
        },
        Motion.state(),
        label = "timerTime",
    )
    val buttonEdge = BoxPadding - IconButtonReach
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = BoxPadding, end = buttonEdge, top = buttonEdge, bottom = buttonEdge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimerDial(timer, breath = { pulse?.value ?: 1f })
        Spacer(Modifier.width(Space.s12))
        Row(
            modifier = Modifier.weight(1f).graphicsLayer { alpha = pulse?.value ?: 1f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = timer.label,
                style = AromaTheme.type.meta,
                color = if (finished) colors.accent else colors.inkSecondary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            AnimatedContent(
                targetState = finished,
                transitionSpec = { fadeThrough() },
                contentAlignment = Alignment.CenterEnd,
                label = "timerTime",
            ) { done ->
                Text(
                    text = if (done) stringResource(R.string.action_done) else formatClock(timer.remainingSeconds),
                    style = AromaTheme.type.numeral,
                    color = timeColor,
                    maxLines = 1,
                    modifier = Modifier.figuresCentredInLine(AromaTheme.type.numeral.fontSize),
                )
            }
        }
        Spacer(Modifier.width(Space.s20 - IconButtonReach))
        AnimatedVisibility(
            visible = !finished,
            enter = fadeIn(Motion.state()) + expandHorizontally(Motion.state()),
            exit = fadeOut(Motion.edge()) + shrinkHorizontally(Motion.state()),
        ) {
            IconButton(
                icon = if (timer.isRunning) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                contentDescription = stringResource(if (timer.isRunning) R.string.cook_timer_pause else R.string.cook_timer_resume),
                onClick = onToggle,
            )
        }
        IconButton(R.drawable.ic_close, stringResource(R.string.cook_timer_stop), onDismiss)
    }
}

@Composable
private fun TimerDial(timer: CookTimerUi, breath: () -> Float) {
    val colors = AromaTheme.colors
    val left by animateFloatAsState(
        if (timer.isFinished) 1f else timer.left,
        if (timer.isRunning) tween(SECOND, easing = LinearEasing) else Motion.state(),
        label = "timerLeft",
    )
    val lit = timer.isRunning || timer.isFinished
    val arc by animateColorAsState(if (lit) colors.accent else colors.inkSecondary, Motion.state(), label = "timerArc")
    Spacer(
        Modifier
            .size(Glyph.control)
            .graphicsLayer { alpha = breath() }
            .drawBehind {
                val stroke = DialStroke.toPx()
                val inset = stroke / 2
                val ring = Size(size.width - stroke, size.height - stroke)
                drawArc(colors.surfacePressed, 0f, FULL_TURN, useCenter = false, Offset(inset, inset), ring, style = Stroke(stroke))
                if (left > 0f) {
                    drawArc(
                        arc,
                        startAngle = -QUARTER_TURN,
                        sweepAngle = FULL_TURN * left,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = ring,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            },
    )
}

private val DialStroke = 2.dp
private const val FULL_TURN = 360f
private const val QUARTER_TURN = 90f
private const val SECOND = 1000

/** A finished timer pulses to be seen from across the kitchen. */
@Composable
private fun finishedPulse(): State<Float> =
    rememberInfiniteTransition(label = "timerDone").animateFloat(
        initialValue = 1f,
        targetValue = PULSE_LOW,
        animationSpec = infiniteRepeatable(tween(Motion.PULSE / 2), RepeatMode.Reverse),
        label = "timerPulse",
    )

private const val PULSE_LOW = 0.55f

@Composable
internal fun ExactAlarmHint(visible: Boolean, onAllow: () -> Unit) {
    AnimatedVisibility(visible = visible, enter = RoomOpens, exit = RoomCloses) {
        EmptyState(
            text = stringResource(R.string.cook_exact_alarm_hint),
            actionLabel = stringResource(R.string.cook_exact_alarm_allow),
            onAction = onAllow,
            modifier = Modifier.padding(bottom = Space.s8),
        )
    }
}
