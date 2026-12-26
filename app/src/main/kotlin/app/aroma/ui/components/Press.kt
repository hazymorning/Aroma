package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.followPresses

@Composable
fun Modifier.pressScale(interactionSource: InteractionSource): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(interactionSource) { scale.followPresses(interactionSource, rest = 1f, pressed = Motion.PRESSED_SCALE) }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
