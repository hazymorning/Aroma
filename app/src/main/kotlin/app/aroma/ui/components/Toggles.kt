package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.launch

@Composable
fun Modifier.checks(checked: Boolean, enabled: Boolean = true, role: Role = Role.Checkbox, onToggle: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    return toggleable(checked, enabled = enabled, role = role) { on ->
        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onToggle()
    }
}

/** An empty ring. What is done gets filled in and ticked with one stroke. */
@Composable
internal fun CheckCircle(checked: Boolean, size: Dp = CheckSize) {
    val fill = remember { Animatable(if (checked) 1f else 0f) }
    val draw = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        if (checked) {
            launch { fill.animateTo(1f, Motion.edge()) }
            if (draw.value < 1f) draw.animateTo(1f, Motion.state(delayMillis = Motion.EDGE / 2))
        } else {
            fill.animateTo(0f, Motion.edge())
            draw.snapTo(0f)
        }
    }
    val colors = AromaTheme.colors
    Spacer(
        Modifier.size(size).drawWithCache {
            val ring = CheckRing.toPx()
            val radius = this.size.minDimension / 2
            val tick = tickIn(this.size)
            val length = PathMeasure().apply { setPath(tick, forceClosed = false) }
            val drawn = Path()
            val stroke = Stroke(radius * TICK_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round)
            onDrawBehind {
                val filled = fill.value
                if (filled < 1f) drawCircle(colors.inkTertiary, radius - ring / 2, style = Stroke(ring))
                if (filled <= 0f) return@onDrawBehind
                drawCircle(colors.button, radius * lerp(FILLS_FROM, 1f, filled), alpha = filled)
                drawn.reset()
                length.getSegment(0f, length.length * draw.value, drawn)
                drawPath(drawn, colors.onButton, alpha = filled, style = stroke)
            }
        },
    )
}

private fun tickIn(size: Size): Path =
    Path().apply {
        moveTo(size.width * 0.3f, size.height * 0.515f)
        lineTo(size.width * 0.445f, size.height * 0.655f)
        lineTo(size.width * 0.71f, size.height * 0.37f)
    }

val CheckSize: Dp = 27.dp
private val CheckRing = 1.75.dp
private const val TICK_WIDTH = 0.17f
private const val FILLS_FROM = 0.7f

@Composable
internal fun AromaSwitch(checked: Boolean) {
    val colors = AromaTheme.colors
    val on = animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "switch")
    Spacer(
        Modifier.size(SwitchWidth, SwitchHeight).drawBehind {
            val height = size.height
            val round = CornerRadius(height / 2)
            val along = if (layoutDirection == LayoutDirection.Rtl) 1f - on.value else on.value
            drawRoundRect(colors.raised, cornerRadius = round, alpha = 1f - on.value)
            drawRoundRect(colors.button, cornerRadius = round, alpha = on.value)
            drawCircle(
                color = lerp(if (colors.isDark) colors.inkSecondary else Color.White, colors.onButton, on.value),
                radius = height / 2 - SwitchInset.toPx(),
                center = Offset(height / 2 + (size.width - height) * along, height / 2),
            )
        },
    )
}

private val SwitchWidth = 50.dp
internal val SwitchHeight = 30.dp
private val SwitchInset = 3.dp
