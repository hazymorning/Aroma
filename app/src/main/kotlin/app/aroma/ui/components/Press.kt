package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.followPresses
import app.aroma.ui.theme.pressTintIn

@Composable
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(interactionSource) { scale.followPresses(interactionSource, rest = 1f, pressed = Motion.PRESSED_SCALE) }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** Shows a press, the pointer and the focus in the [shape] of what is tapped. */
fun Modifier.pressTint(interactionSource: InteractionSource, shape: Shape): Modifier = clip(shape).indication(interactionSource, PressTint)

/** The same around words: it reaches a little past them, and they stand where the layout puts them. */
fun Modifier.pressTintAround(interactionSource: InteractionSource, shape: Shape): Modifier =
    reaching(Space.s4).indication(interactionSource, pressTintIn(shape)).padding(horizontal = Space.s4)

private fun Modifier.reaching(beyond: Dp): Modifier =
    layout { measurable, constraints ->
        val reach = beyond.roundToPx()
        val placeable = measurable.measure(constraints.offset(horizontal = reach * 2))
        layout(placeable.width - reach * 2, placeable.height) { placeable.place(-reach, 0) }
    }
