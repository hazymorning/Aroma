package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.launch

@Composable
@ReadOnlyComposable
fun Modifier.checks(checked: Boolean, enabled: Boolean = true, role: Role = Role.Checkbox, onToggle: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return toggleable(checked, enabled = enabled, role = role) { on ->
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onToggle()
    }
}

@Composable
internal fun CheckCircle(checked: Boolean, size: Dp = CheckSize) {
    val fill = remember { Animatable(if (checked) 1f else 0f) }
    val draw = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        if (checked) {
            launch { fill.animateTo(1f, Motion.edge()) }
            if (draw.value < 1f) draw.animateTo(1f, Motion.state(delayMillis = Motion.EDGE))
        } else {
            fill.animateTo(0f, Motion.edge())
            draw.snapTo(0f)
        }
    }
    val colors = AromaTheme.colors
    val ground = AromaTheme.tonalFill
    Spacer(
        Modifier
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

@Composable
internal fun AromaSwitch(checked: Boolean) {
    val colors = AromaTheme.colors
    val on = animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "switch")
    Spacer(
        Modifier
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

private val SwitchWidth = 52.dp
internal val SwitchHeight = 32.dp
private val SwitchKnob = 24.dp
