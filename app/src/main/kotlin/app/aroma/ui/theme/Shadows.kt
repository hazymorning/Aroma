package app.aroma.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

@Immutable
data class ShadowLayer(val offsetY: Dp, val blur: Dp, val opacity: Float)

@Immutable
class AromaShadows(dark: Boolean) {
    private val density = if (dark) 2f else 1f

    private fun layers(vararg layers: ShadowLayer) = layers.map { it.copy(opacity = it.opacity * density) }

    /** Bars that float over a page. */
    val bar = layers(ShadowLayer(2.dp, 6.dp, 0.04f), ShadowLayer(14.dp, 40.dp, 0.16f))

    /** Round buttons that float there. */
    val button = layers(ShadowLayer(1.dp, 3.dp, 0.04f), ShadowLayer(4.dp, 14.dp, 0.07f))

    /** Photos that lie over each other. */
    val photo = layers(ShadowLayer(6.dp, 18.dp, 0.18f))
    val sheet = layers(ShadowLayer((-2).dp, 8.dp, 0.06f), ShadowLayer((-12).dp, 40.dp, 0.12f))
    val menu = layers(ShadowLayer(2.dp, 6.dp, 0.05f), ShadowLayer(10.dp, 26.dp, 0.15f))
}

fun List<ShadowLayer>.reach(): Dp = maxOf { it.blur + it.offsetY }

@Composable
fun Modifier.layeredShadow(
    layers: List<ShadowLayer>,
    shape: Shape = RectangleShape,
    top: () -> Float = { 0f },
    alpha: () -> Float = { 1f },
): Modifier {
    val shadows = LocalGraphicsContext.current.shadowContext
    val shadowColor = AromaTheme.colors.shadow
    val painters =
        remember(layers, shape, shadowColor, shadows) {
            layers.map { layer ->
                shadows.createDropShadowPainter(
                    shape,
                    Shadow(radius = layer.blur, color = shadowColor, alpha = layer.opacity, offset = DpOffset(0.dp, layer.offsetY)),
                )
            }
        }
    return drawBehind {
        val shown = alpha()
        if (shown <= 0f) return@drawBehind
        translate(top = top()) { painters.forEach { painter -> with(painter) { draw(size, alpha = shown) } } }
    }
}
