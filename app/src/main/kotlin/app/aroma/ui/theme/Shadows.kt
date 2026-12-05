package app.aroma.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/** One layer of a stacked shadow, in the theme's shadow colour. */
@Immutable
data class ShadowLayer(val offsetY: Dp, val blur: Dp, val opacity: Float)

/**
 * Layered warm shadows, cast only by surfaces that float over the page.
 * Dark mode doubles their opacity; bars there also stand out by a lighter fill.
 */
@Immutable
class AromaShadows(dark: Boolean) {
    private val density = if (dark) 2f else 1f

    private fun layers(vararg layers: ShadowLayer) = layers.map { it.copy(opacity = it.opacity * density) }

    /** Navigation and action bars; casts upward onto the page. */
    val bottomBar = layers(ShadowLayer((-1).dp, 3.dp, 0.05f), ShadowLayer((-6).dp, 16.dp, 0.06f), ShadowLayer((-16).dp, 40.dp, 0.06f))

    /** The collapsed header, once content scrolls beneath it. */
    val topBar = layers(ShadowLayer(1.dp, 3.dp, 0.04f), ShadowLayer(6.dp, 16.dp, 0.05f))

    val sheet = layers(ShadowLayer((-2).dp, 8.dp, 0.06f), ShadowLayer((-12).dp, 40.dp, 0.10f))

    /** Menus and the snackbar. */
    val menu = layers(ShadowLayer(2.dp, 6.dp, 0.06f), ShadowLayer(12.dp, 32.dp, 0.10f))
}

/** Draws [layers] in the theme's shadow colour; [alpha] fades the whole stack. */
@Composable
@ReadOnlyComposable
fun Modifier.layeredShadow(layers: List<ShadowLayer>, shape: Shape = RectangleShape, alpha: Float = 1f): Modifier {
    if (alpha <= 0f) return this
    val color = AromaTheme.colors.shadow
    return layers.fold(this) { modifier, layer ->
        modifier.dropShadow(
            shape,
            Shadow(radius = layer.blur, color = color, alpha = layer.opacity * alpha, offset = DpOffset(0.dp, layer.offsetY)),
        )
    }
}

/** Reads [alpha] while drawing, so an animated fade costs no recomposition. */
@Composable
@ReadOnlyComposable
fun Modifier.layeredShadow(layers: List<ShadowLayer>, shape: Shape = RectangleShape, alpha: () -> Float): Modifier {
    val shadowColor = AromaTheme.colors.shadow
    return layers.fold(this) { modifier, layer ->
        modifier.dropShadow(shape) {
            radius = layer.blur.toPx()
            color = shadowColor
            this.alpha = layer.opacity * alpha()
            offset = Offset(0f, layer.offsetY.toPx())
        }
    }
}

/**
 * For content drawn [top] px below its layout position, like a sheet. Both lambdas are read while drawing
 * and the blurred painters are cached, so each frame neither recomposes nor re-blurs.
 */
@Composable
fun Modifier.layeredShadow(layers: List<ShadowLayer>, shape: Shape, top: () -> Float, alpha: () -> Float): Modifier {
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
