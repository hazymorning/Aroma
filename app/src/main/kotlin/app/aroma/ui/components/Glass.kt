package app.aroma.ui.components

import android.os.Build
import android.view.ViewTreeObserver
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.node.requireView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DarkColors
import app.aroma.ui.theme.Motion
import kotlin.math.roundToInt

/** What lies below bars and buttons of glass, which show it blurred. */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    internal var place: LayoutCoordinates? = null

    /** Whether a photo lies below the buttons at the top of the page. */
    internal var photoAtTop by mutableStateOf(false)
}

@Composable
internal fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** Everything in the [content] can be seen through the glass that lies over it. What is glass in there blurs nothing itself. */
@Composable
internal fun BelowGlass(backdrop: Backdrop, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.then(if (canBlur) BackdropElement(backdrop) else Modifier)) {
        CompositionLocalProvider(LocalBackdrop provides null) { content() }
    }
}

private val canBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

private data class BackdropElement(val backdrop: Backdrop) : ModifierNodeElement<BackdropNode>() {
    override fun create() = BackdropNode(backdrop)

    override fun update(node: BackdropNode) {
        node.backdrop = backdrop
    }
}

private class BackdropNode(var backdrop: Backdrop) :
    Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode {
    override fun ContentDrawScope.draw() {
        backdrop.layer.record { this@draw.drawContent() }
        drawLayer(backdrop.layer)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        backdrop.place = coordinates
    }
}

/**
 * Frosted glass over the page. Phones before Android 12 can't blur, so there it lets less of the page through. A touch beside the
 * buttons on it goes no further than the glass.
 */
@Composable
@ReadOnlyComposable
internal fun Modifier.glass(shape: Shape = CircleShape, colors: AromaColors = AromaTheme.colors): Modifier {
    val backdrop = LocalBackdrop.current
    val fill = if (backdrop != null && !canBlur) colors.glassSolid else colors.glass
    return clip(shape)
        .then(if (backdrop != null && canBlur) GlassElement(backdrop) else Modifier)
        .background(fill)
        .litEdge(shape, colors.glassEdge, colors.highlight)
        .then(StopsTouches)
}

private val StopsTouches = Modifier.pointerInput(Unit) {}

/** What the buttons at the top of a page are made of. Over a photo that is dark glass in the light theme, too. */
@Composable
internal fun headGlass(): AromaColors {
    val colors = AromaTheme.colors
    val overPhoto = LocalBackdrop.current?.photoAtTop == true && !colors.isDark
    val dark by animateFloatAsState(if (overPhoto) 1f else 0f, Motion.state(), label = "headGlass")
    if (dark == 0f) return colors
    return colors.copy(
        ink = lerp(colors.ink, DarkColors.ink, dark),
        glass = lerp(colors.glass, DarkColors.glass, dark),
        glassSolid = lerp(colors.glassSolid, DarkColors.glassSolid, dark),
        glassEdge = lerp(colors.glassEdge, DarkColors.glassEdge, dark),
        highlight = lerp(colors.highlight, DarkColors.highlight, dark),
    )
}

/** A hairline around a surface that is a little lighter at its upper edge. */
internal fun Modifier.litEdge(shape: Shape, edge: Color, highlight: Color): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val top =
            edge.copy(
                alpha = (edge.alpha + highlight.alpha).coerceAtMost(1f),
                red = highlight.red,
                green = highlight.green,
                blue = highlight.blue,
            )
        val light = Brush.verticalGradient(0f to top, 0.5f to edge, 1f to edge)
        val line = Stroke(HairLine.toPx() * 2)
        onDrawWithContent {
            drawContent()
            drawOutline(outline, light, style = line)
        }
    }

private data class GlassElement(val backdrop: Backdrop) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(backdrop)

    override fun update(node: GlassNode) {
        node.backdrop = backdrop
    }
}

/**
 * What scrolls below draws itself anew without telling the glass, so the blurred picture is taken again before every frame
 * of the window. While nothing moves there are no frames, and it costs nothing.
 */
private class GlassNode(var backdrop: Backdrop) :
    Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode {
    private var blurred: GraphicsLayer? = null
    private var place: LayoutCoordinates? = null
    private var size = IntSize.Zero
    private val beforeFrame =
        ViewTreeObserver.OnPreDrawListener {
            take()
            true
        }

    override fun onAttach() {
        blurred =
            requireGraphicsContext().createGraphicsLayer().apply {
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(VIVID) })
            }
        requireView().viewTreeObserver.addOnPreDrawListener(beforeFrame)
    }

    override fun onDetach() {
        requireView().viewTreeObserver.removeOnPreDrawListener(beforeFrame)
        blurred?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        blurred = null
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        place = coordinates
    }

    /** Takes in a little more than the glass covers, or its edges would show less than what is there. */
    private fun take() {
        val layer = blurred ?: return
        val own = place?.takeIf { it.isAttached } ?: return
        val below = backdrop.place?.takeIf { it.isAttached } ?: return
        if (size == IntSize.Zero || backdrop.layer.isReleased) return
        val density = requireDensity()
        val radius = with(density) { GlassBlur.toPx() }
        val margin = (radius * 2).roundToInt()
        val shift = own.localPositionOf(below, Offset.Zero)
        layer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        layer.topLeft = IntOffset(-margin, -margin)
        layer.record(density, requireLayoutDirection(), IntSize(size.width + margin * 2, size.height + margin * 2)) {
            translate(shift.x + margin, shift.y + margin) { drawLayer(backdrop.layer) }
        }
    }

    override fun ContentDrawScope.draw() {
        this@GlassNode.size = IntSize(size.width.roundToInt(), size.height.roundToInt())
        take()
        blurred?.let { drawLayer(it) }
        drawContent()
    }
}

private val GlassBlur = 24.dp
internal val HairLine = 0.75.dp
private const val VIVID = 1.6f
