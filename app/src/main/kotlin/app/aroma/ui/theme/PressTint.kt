package app.aroma.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val PressTint: IndicationNodeFactory = Tint(onInk = false)
val PressTintOnInk: IndicationNodeFactory = Tint(onInk = true)
val PointerTint: IndicationNodeFactory = Tint(onInk = false, presses = false)

private data class Tint(private val onInk: Boolean, private val presses: Boolean = true) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TintNode(interactionSource, onInk, presses)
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

    override fun onDetach() {
        pressed = Animatable(0f)
        hovered = Animatable(0f)
        focused = Animatable(0f)
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val colors = currentValueOf(LocalAromaColors)
        val ink = maxOf(pressed.value * PRESS, hovered.value * HOVER)
        if (ink > 0f) drawRect((if (onInk) colors.onInk else colors.ink).copy(alpha = ink * if (onInk) ON_INK else 1f))
        val focus = focused.value
        if (focus > 0f) drawRect(if (onInk) colors.onInk.copy(alpha = FOCUS_ON_INK * focus) else colors.accent.copy(alpha = FOCUS * focus))
    }
}

internal const val PRESS = 0.06f
private const val HOVER = 0.04f
private const val ON_INK = 2f
private const val FOCUS = 0.16f
private const val FOCUS_ON_INK = 0.24f

internal suspend fun Animatable<Float, AnimationVector1D>.followPresses(interactionSource: InteractionSource, rest: Float, pressed: Float) =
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
                        animateTo(pressed, Motion.edge())
                    } else {
                        val left = (pressed - value) / (pressed - rest)
                        if (tapped && left > 0f) animateTo(pressed, tween((left * Motion.EDGE).roundToInt(), easing = Motion.Decelerate))
                        animateTo(rest, Motion.state())
                    }
                }
        }
    }
