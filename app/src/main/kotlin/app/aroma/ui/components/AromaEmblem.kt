package app.aroma.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DarkEmblem
import app.aroma.ui.theme.EmblemColors
import app.aroma.ui.theme.LightEmblem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun AromaEmblem(turning: Boolean, growth: () -> Float, modifier: Modifier = Modifier) {
    val tones = if (AromaTheme.colors.isDark) DarkEmblem else LightEmblem
    val markVector = ImageVector.vectorResource(R.drawable.aroma_mark)
    val art = remember(markVector) { EmblemArt(markVector) }
    val grain = remember { ShaderBrush(ImageShader(grainTile(), TileMode.Repeated, TileMode.Repeated)) }
    val still = reducedMotion()
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(turning, still) {
        if (!turning || still) return@LaunchedEffect
        val from = seconds.floatValue
        val start = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { seconds.floatValue = from + (it - start) / MILLIS_PER_SECOND }
    }
    val grown = if (still) ({ GROWTH_SECONDS }) else growth
    val leaves = { turned(seconds.floatValue, LEAVES_TURN) + spun(grown(), LEAVES_SPIN) }
    Box(
        modifier
            .aspectRatio(1f)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(grain, blendMode = BlendMode.DstOut)
            },
    ) {
        Layer(
            rotation = leaves,
            scale = { breath(seconds.floatValue) * scaled(LEAVES_FROM, opened(grown(), LEAVES_START)) },
            alpha = { faded(opened(grown(), LEAVES_START)) },
        ) { drawLeaves(art.leaf, tones, offset = 0f) }
        Layer(
            rotation = leaves,
            scale = { breath(seconds.floatValue) * scaled(LEAVES_FROM, opened(grown(), SPROUTS_START)) },
            alpha = { faded(opened(grown(), SPROUTS_START)) },
        ) { drawLeaves(art.sprout, tones, offset = 0.5f) }
        Layer(
            rotation = { -turned(seconds.floatValue, DOTS_TURN) - spun(grown(), DOTS_SPIN) },
            scale = { scaled(RING_FROM, opened(grown(), RING_START)) },
            alpha = { faded(opened(grown(), RING_START)) },
        ) { drawRing(tones) }
        Canvas(Modifier.matchParentSize()) { inUnits { drawMark(art.mark, tones) } }
    }
}

@Composable
private fun BoxScope.Layer(rotation: () -> Float, scale: () -> Float, alpha: () -> Float, draw: DrawScope.() -> Unit) {
    Canvas(
        Modifier.matchParentSize().graphicsLayer {
            rotationZ = rotation()
            scaleX = scale()
            scaleY = scale()
            this.alpha = alpha()
        },
    ) { inUnits(draw) }
}

private fun turned(seconds: Float, secondsPerTurn: Float): Float = FULL_TURN * (seconds / secondsPerTurn % 1f)

private fun breath(seconds: Float): Float = 1f - BREATH * (1f - cos(2 * PI.toFloat() * seconds / BREATH_SECONDS)) / 2

private fun opened(seconds: Float, start: Float): Float = Grow.transform(((seconds - start) / GROW_SECONDS).coerceIn(0f, 1f))

private fun scaled(from: Float, opened: Float): Float = from + (1f - from) * opened

private fun faded(opened: Float): Float = (opened / FADE_SHARE).coerceAtMost(1f)

private fun spun(seconds: Float, degrees: Float): Float {
    val left = 1f - (seconds / GROWTH_SECONDS).coerceIn(0f, 1f)
    return degrees * (1f - left * left * left * left)
}

private fun DrawScope.inUnits(draw: DrawScope.() -> Unit) {
    val unit = size.minDimension / UNITS
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(unit, unit, Offset.Zero)
    }) { draw() }
}

private fun DrawScope.drawLeaves(leaf: Path, tones: EmblemColors, offset: Float) {
    repeat(LEAVES) { i -> rotate((i + offset) * FULL_TURN / LEAVES, Offset.Zero) { drawPath(leaf, tones.ornament) } }
}

private fun DrawScope.drawRing(tones: EmblemColors) {
    drawCircle(tones.line, radius = RING_RADIUS, center = Offset.Zero, style = Stroke(RING_WIDTH))
    repeat(DOTS) { i ->
        val angle = (i + 0.5f) / DOTS * 2 * PI.toFloat()
        drawCircle(tones.line, radius = DOT_SIZE, center = Offset(DOT_RADIUS * sin(angle), -DOT_RADIUS * cos(angle)))
    }
}

private fun DrawScope.drawMark(mark: Path, tones: EmblemColors) {
    val size = MARK_RADIUS / MARK_GRID_RADIUS
    withTransform({
        scale(size, size, Offset.Zero)
        translate(-MARK_GRID_RADIUS, -MARK_GRID_RADIUS)
    }) {
        if (tones.steam.isNotEmpty()) {
            drawCircle(
                Brush.linearGradient(tones.steam, MarkLight, MarkShade),
                radius = MARK_GRID_RADIUS - STEAM_INSET,
                center = Offset(MARK_GRID_RADIUS, MARK_GRID_RADIUS),
            )
        }
        drawPath(mark, Brush.linearGradient(tones.disc, MarkLight, MarkShade))
    }
}

private class EmblemArt(markVector: ImageVector) {
    val leaf = leaf(foot = 70f, length = 46f, halfWidth = 6.8f, rib = 0.85f)
    val sprout = leaf(foot = 74f, length = 24f, halfWidth = 3.9f, rib = 0.6f)
    val mark = Path().apply { pathsOf(markVector).forEach { addPath(it) } }
}

private fun leaf(foot: Float, length: Float, halfWidth: Float, rib: Float): Path {
    val axis = LeafAxis(foot, length)
    val blade = axis.band(0f, 1f, left = LEAF_LEFT) { t -> halfWidth * sin(PI.toFloat() * t.pow(LEAF_WIDEST)) }
    val stalk = axis.band(-STALK / length, STALK_IN / length) { STALK_WIDTH / 2 }
    val midrib = axis.band(RIB_FROM, RIB_TO) { t -> rib / 2 * (1f - RIB_TAPER * (t - RIB_FROM) / (RIB_TO - RIB_FROM)) }
    val solid = Path().apply { op(blade, stalk, PathOperation.Union) }
    return Path().apply { op(solid, midrib, PathOperation.Difference) }
}

private class LeafAxis(private val foot: Float, private val length: Float) {
    fun at(t: Float) = Offset(LEAF_BEND * length * t * t, -(foot + length * t))

    fun right(t: Float): Offset {
        val along = Offset(2 * LEAF_BEND * length * t, -length)
        return Offset(-along.y, along.x) / along.getDistance()
    }

    fun band(from: Float, to: Float, left: Float = 1f, half: (Float) -> Float): Path =
        Path().apply {
            val steps = (0..LEAF_STEPS).map { from + (to - from) * it / LEAF_STEPS }
            val start = at(from) + right(from) * half(from)
            moveTo(start.x, start.y)
            steps.drop(1).forEach { t -> (at(t) + right(t) * half(t)).let { lineTo(it.x, it.y) } }
            steps.asReversed().forEach { t -> (at(t) - right(t) * (half(t) * left)).let { lineTo(it.x, it.y) } }
            close()
        }
}

private fun grainTile(): ImageBitmap {
    val random = Random(GRAIN_SEED)
    val pixels =
        IntArray(GRAIN_TILE * GRAIN_TILE) {
            if (random.nextFloat() < GRAIN_DENSITY) {
                val alpha = (GRAIN_MIN + random.nextFloat() * (GRAIN_MAX - GRAIN_MIN)) * 255
                alpha.toInt() shl 24
            } else {
                0
            }
        }
    return Bitmap.createBitmap(pixels, GRAIN_TILE, GRAIN_TILE, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val UNITS = 300f
private const val FULL_TURN = 360f
internal const val MILLIS_PER_SECOND = 1000f

private const val LEAVES = 12
private const val DOTS = 24
private const val RING_RADIUS = 120f
private const val RING_WIDTH = 0.9f
private const val DOT_RADIUS = 130f
private const val DOT_SIZE = 2.3f
private const val LEAF_BEND = -0.1f
private const val LEAF_WIDEST = 0.82f
private const val LEAF_LEFT = 0.88f
private const val LEAF_STEPS = 32
private const val STALK = 5f
private const val STALK_IN = 2f
private const val STALK_WIDTH = 1f
private const val RIB_FROM = 0.06f
private const val RIB_TO = 0.86f
private const val RIB_TAPER = 0.75f
private const val MARK_RADIUS = 64f
private const val MARK_GRID_RADIUS = 32f
private const val STEAM_INSET = 0.5f
private val MarkLight = Offset(12f, 4f)
private val MarkShade = Offset(52f, 61.33f)
private const val LEAVES_TURN = 90f
private const val DOTS_TURN = 60f
internal const val GROWTH_SECONDS = 3.4f
private const val GROW_SECONDS = 2.2f
private const val LEAVES_START = 0f
private const val SPROUTS_START = 0.15f
private const val RING_START = 0.35f
private const val LEAVES_SPIN = 140f
private const val DOTS_SPIN = 80f
private const val LEAVES_FROM = 0.56f
private const val RING_FROM = 0.84f
private const val FADE_SHARE = 0.25f
private val Grow = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)
private const val BREATH = 0.025f
private const val BREATH_SECONDS = 8f

private const val GRAIN_SEED = 7
private const val GRAIN_TILE = 128
private const val GRAIN_DENSITY = 0.18f
private const val GRAIN_MIN = 0.25f
private const val GRAIN_MAX = 0.6f
