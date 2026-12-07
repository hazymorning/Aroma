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

/**
 * Aroma's mark in a ring of leaves in one quiet tone, printed with a fine grain. While [turning], the leaves turn
 * slowly and breathe a little, and the ring of dots turns the other way; the mark stays still. [growth] is the time
 * in seconds since the emblem came into view: the leaves and the ring grow out from under the mark, turning fast at
 * first and slowing until they turn at their usual pace. With the system's animations off, it is shown fully grown
 * and does not move.
 */
@Composable
fun AromaEmblem(turning: Boolean, modifier: Modifier = Modifier, growth: () -> Float = { GROWTH_SECONDS }) {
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
            // The grain is punched out of everything drawn, in place, so the paper shows through as in a print.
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

/** Part of the emblem, drawn once and moved as a layer. The values are read in the layer, so motion causes no recomposition. */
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

/** Degrees turned clockwise after [seconds] at a whole turn every [secondsPerTurn]. */
private fun turned(seconds: Float, secondsPerTurn: Float): Float = FULL_TURN * (seconds / secondsPerTurn % 1f)

/** The leaves' size after [seconds]: a slow, slight breath in and out. */
private fun breath(seconds: Float): Float = 1f - BREATH * (1f - cos(2 * PI.toFloat() * seconds / BREATH_SECONDS)) / 2

/** How far a part has grown, from 0 to 1, [seconds] into the growth when it starts [start] seconds in. */
private fun opened(seconds: Float, start: Float): Float = Grow.transform(((seconds - start) / GROW_SECONDS).coerceIn(0f, 1f))

/** A part's scale when it has grown by [opened], from [from], where it is still hidden under the mark. */
private fun scaled(from: Float, opened: Float): Float = from + (1f - from) * opened

/** A part fades in during the first [FADE_SHARE] of its growth, so it doesn't pop in. */
private fun faded(opened: Float): Float = (opened / FADE_SHARE).coerceAtMost(1f)

/**
 * Extra degrees turned [seconds] into the growth, [degrees] in all. The extra speed is highest at the start and
 * falls away as a cube, so speed and acceleration both reach zero together and the usual turn takes over without
 * a jolt.
 */
private fun spun(seconds: Float, degrees: Float): Float {
    val left = 1f - (seconds / GROWTH_SECONDS).coerceIn(0f, 1f)
    return degrees * (1f - left * left * left * left)
}

/** Draws in the emblem's grid of 300 units around its centre, whatever its size. */
private fun DrawScope.inUnits(draw: DrawScope.() -> Unit) {
    val unit = size.minDimension / UNITS
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(unit, unit, Offset.Zero)
    }) { draw() }
}

/** Twelve of [leaf] around the mark, [offset] of a step along: the slender leaves at 0, the small ones between at 0.5. */
private fun DrawScope.drawLeaves(leaf: Path, tones: EmblemColors, offset: Float) {
    repeat(LEAVES) { i -> rotate((i + offset) * FULL_TURN / LEAVES, Offset.Zero) { drawPath(leaf, tones.ornament) } }
}

/** A fine circle around the leaves and a ring of dots beyond it. */
private fun DrawScope.drawRing(tones: EmblemColors) {
    drawCircle(tones.line, radius = RING_RADIUS, center = Offset.Zero, style = Stroke(RING_WIDTH))
    repeat(DOTS) { i ->
        val angle = (i + 0.5f) / DOTS * 2 * PI.toFloat()
        drawCircle(tones.line, radius = DOT_SIZE, center = Offset(DOT_RADIUS * sin(angle), -DOT_RADIUS * cos(angle)))
    }
}

/**
 * The mark, a disc with two threads of steam cut out of it, in its own 64-unit grid. Where the steam has a
 * colour of its own, a disc of it lies underneath, a little smaller so no rim of it shows around the mark.
 */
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

/** The emblem's shapes in its own units; made once. */
private class EmblemArt(markVector: ImageVector) {
    val leaf = leaf(foot = 70f, length = 46f, halfWidth = 6.8f, rib = 0.85f)
    val sprout = leaf(foot = 74f, length = 24f, halfWidth = 3.9f, rib = 0.6f)
    val mark = Path().apply { pathsOf(markVector).forEach { addPath(it) } }
}

/**
 * A leaf pointing up from radius [foot] on a short stalk: widest a little below its middle, one side a little
 * fuller, its tip bending back against the turn, and its midrib left open as a fine line, as a print leaves it.
 */
private fun leaf(foot: Float, length: Float, halfWidth: Float, rib: Float): Path {
    val axis = LeafAxis(foot, length)
    val blade = axis.band(0f, 1f, left = LEAF_LEFT) { t -> halfWidth * sin(PI.toFloat() * t.pow(LEAF_WIDEST)) }
    val stalk = axis.band(-STALK / length, STALK_IN / length) { STALK_WIDTH / 2 }
    val midrib = axis.band(RIB_FROM, RIB_TO) { t -> rib / 2 * (1f - RIB_TAPER * (t - RIB_FROM) / (RIB_TO - RIB_FROM)) }
    val solid = Path().apply { op(blade, stalk, PathOperation.Union) }
    return Path().apply { op(solid, midrib, PathOperation.Difference) }
}

/** A leaf's middle line, from radius [foot] outwards for [length], bending back by [LEAF_BEND] of it at the tip. */
private class LeafAxis(private val foot: Float, private val length: Float) {
    fun at(t: Float) = Offset(LEAF_BEND * length * t * t, -(foot + length * t))

    /** One unit to the right of the line at [t], as the leaf points up. */
    fun right(t: Float): Offset {
        val along = Offset(2 * LEAF_BEND * length * t, -length)
        return Offset(-along.y, along.x) / along.getDistance()
    }

    /** The shape along the line from [from] to [to], [half] wide on the right at each point and [left] times that on the left. */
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

/** A tile of fine specks, the same each time, where a print would miss ink. */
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

/** A leaf's tip bends back against the turn by this share of its length; widest where [LEAF_WIDEST] puts it. */
private const val LEAF_BEND = -0.1f
private const val LEAF_WIDEST = 0.82f

/** The left side's width against the right's, as no leaf is quite even. */
private const val LEAF_LEFT = 0.88f
private const val LEAF_STEPS = 32

/** The stalk runs this far below the leaf and on into it, at this width. */
private const val STALK = 5f
private const val STALK_IN = 2f
private const val STALK_WIDTH = 1f

/** The open midrib runs between these shares of the leaf's length and narrows by [RIB_TAPER] towards the tip. */
private const val RIB_FROM = 0.06f
private const val RIB_TO = 0.86f
private const val RIB_TAPER = 0.75f

/** The mark's radius in the emblem, and in the 64-unit grid of its drawable. */
private const val MARK_RADIUS = 64f
private const val MARK_GRID_RADIUS = 32f
private const val STEAM_INSET = 0.5f

/** Its colours run from light at the upper left to shade at the lower right, as in the app icon. */
private val MarkLight = Offset(12f, 4f)
private val MarkShade = Offset(52f, 61.33f)

/** Seconds a whole turn takes: the leaves slow enough to calm, the dots, the other way, quick enough to be seen to. */
private const val LEAVES_TURN = 90f
private const val DOTS_TURN = 60f

/**
 * The growth: each part grows for [GROW_SECONDS], the slender leaves first, then the small ones, then the ring. From
 * the start, the leaves turn [LEAVES_SPIN] and the dots [DOTS_SPIN] more than their usual turn, both slowing to it by
 * [GROWTH_SECONDS], when all is grown.
 */
internal const val GROWTH_SECONDS = 3.4f
private const val GROW_SECONDS = 2.2f
private const val LEAVES_START = 0f
private const val SPROUTS_START = 0.15f
private const val RING_START = 0.35f
private const val LEAVES_SPIN = 140f
private const val DOTS_SPIN = 80f

/** Scales at which the leaves still lie under the mark, and from which the ring widens into place. */
private const val LEAVES_FROM = 0.56f
private const val RING_FROM = 0.84f

/** A part fades in over this share of its growth. */
private const val FADE_SHARE = 0.25f

/** Gentle start, steady middle, long slow end, no overshoot. */
private val Grow = CubicBezierEasing(0.25f, 0.1f, 0.25f, 1f)

/** The leaves shrink by this share at most, and back, once in [BREATH_SECONDS]. */
private const val BREATH = 0.025f
private const val BREATH_SECONDS = 8f

private const val GRAIN_SEED = 7
private const val GRAIN_TILE = 128
private const val GRAIN_DENSITY = 0.18f
private const val GRAIN_MIN = 0.25f
private const val GRAIN_MAX = 0.6f
