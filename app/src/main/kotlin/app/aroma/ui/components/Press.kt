package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import app.aroma.ui.theme.LocalAromaColors
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * App-wide indication, set by the theme, instead of a ripple: a faint ink overlay while pressed, a fainter one
 * while the pointer rests on it, and a sage one while it has the keyboard's focus. Drawn where the control clips
 * its content, so all three take its shape.
 */
val PressTint: IndicationNodeFactory = Tint(onInk = false)

/** [PressTint] for ink-filled surfaces such as the primary button. */
val PressTintOnInk: IndicationNodeFactory = Tint(onInk = true)

/** For controls that show no press, such as the tabs: a resting pointer and the keyboard's focus still show. */
val PointerTint: IndicationNodeFactory = Tint(onInk = false, presses = false)

private class Tint(private val onInk: Boolean, private val presses: Boolean = true) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TintNode(interactionSource, onInk, presses)

    override fun equals(other: Any?): Boolean = other is Tint && other.onInk == onInk && other.presses == presses

    override fun hashCode(): Int = 31 * onInk.hashCode() + presses.hashCode()
}

private class TintNode(private val interactionSource: InteractionSource, private val onInk: Boolean, private val presses: Boolean) :
    Modifier.Node(),
    DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private var pressed = Animatable(0f)
    private var hovered = Animatable(0f)
    private var focused = Animatable(0f)

    override fun onAttach() {
        if (presses) coroutineScope.launch { pressed.followPresses(interactionSource, rest = 0f, pressed = 1f) }
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is HoverInteraction.Enter -> launch { hovered.animateTo(1f, Motion.edge()) }
                    is HoverInteraction.Exit -> launch { hovered.animateTo(0f, Motion.edge()) }
                    is FocusInteraction.Focus -> launch { focused.animateTo(1f, Motion.edge()) }
                    is FocusInteraction.Unfocus -> launch { focused.animateTo(0f, Motion.edge()) }
                }
            }
        }
    }

    // A reattached node, e.g. reused in a lazy list, must start at rest.
    override fun onDetach() {
        pressed = Animatable(0f)
        hovered = Animatable(0f)
        focused = Animatable(0f)
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val colors = currentValueOf(LocalAromaColors)
        // A press shows over a hover rather than adding to it.
        val ink = maxOf(pressed.value * PRESS, hovered.value * HOVER)
        if (ink > 0f) drawRect((if (onInk) colors.onInk else colors.ink).copy(alpha = ink * if (onInk) ON_INK else 1f))
        val focus = focused.value
        if (focus > 0f) drawRect(if (onInk) colors.onInk.copy(alpha = FOCUS_ON_INK * focus) else colors.accent.copy(alpha = FOCUS * focus))
    }
}

private const val PRESS = 0.06f
private const val HOVER = 0.04f

/** Ink fills hide a faint tint, so on them it is twice as strong. */
private const val ON_INK = 2f

/** Strong enough to find at a glance across the page. */
private const val FOCUS = 0.16f
private const val FOCUS_ON_INK = 0.24f

/** Shrinks to [Motion.PRESSED_SCALE] in the draw phase, so a press never recomposes or relayouts. */
@Composable
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(interactionSource) { scale.followPresses(interactionSource, rest = 1f, pressed = Motion.PRESSED_SCALE) }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Quick taps still show the full press; a press that becomes a scroll just eases out. */
private suspend fun Animatable<Float, AnimationVector1D>.followPresses(interactionSource: InteractionSource, rest: Float, pressed: Float) =
    coroutineScope {
        val presses = mutableListOf<PressInteraction.Press>()
        var motion: Job? = null
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> presses += interaction
                is PressInteraction.Release -> presses -= interaction.press
                is PressInteraction.Cancel -> presses -= interaction.press
                else -> return@collect
            }
            val down = presses.isNotEmpty()
            val tapped = interaction is PressInteraction.Release
            motion?.cancel()
            motion =
                launch {
                    if (down) {
                        animateTo(pressed, tween(Motion.EDGE, easing = Motion.Decelerate))
                    } else {
                        // Finish the remaining press-in at the pace of a full press.
                        val left = (pressed - value) / (pressed - rest)
                        if (tapped && left > 0f) animateTo(pressed, tween((left * Motion.EDGE).roundToInt(), easing = Motion.Decelerate))
                        animateTo(rest, tween(Motion.STATE, easing = Motion.Decelerate))
                    }
                }
        }
    }
