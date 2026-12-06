package app.aroma.ui.components

import android.graphics.Bitmap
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
import kotlin.math.sin
import kotlin.random.Random

/**
 * Aroma's mark on a quiet rosette in one tone, printed with a fine grain. While [turning] and the system's
 * animations are on, the rosette turns slowly and breathes a little, and the ring of dots turns back; the
 * mark stays still.
 */
@Composable
fun AromaEmblem(turning: Boolean, modifier: Modifier = Modifier) {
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
        Layer(rotation = { turned(seconds.floatValue, PETALS_TURN) }, scale = { breath(seconds.floatValue) }) { drawPetals(art, tones) }
        Layer(rotation = { -turned(seconds.floatValue, DOTS_TURN) }) { drawRing(tones) }
        Canvas(Modifier.matchParentSize()) { inUnits { drawMark(art.mark, tones) } }
    }
}

/** Part of the emblem, drawn once and turned and scaled as a layer, read while drawing so motion composes nothing. */
@Composable
private fun BoxScope.Layer(rotation: () -> Float, scale: () -> Float = { 1f }, draw: DrawScope.() -> Unit) {
    Canvas(
        Modifier.matchParentSize().graphicsLayer {
            rotationZ = rotation()
            scaleX = scale()
            scaleY = scale()
        },
    ) { inUnits(draw) }
}

/** Degrees turned clockwise after [seconds] at a whole turn every [secondsPerTurn]. */
private fun turned(seconds: Float, secondsPerTurn: Float): Float = FULL_TURN * (seconds / secondsPerTurn % 1f)

/** The rosette's size after [seconds]: a slow, slight breath in and out. */
private fun breath(seconds: Float): Float = 1f - BREATH * (1f - cos(2 * PI.toFloat() * seconds / BREATH_SECONDS)) / 2

/** Draws in the emblem's grid of 300 units around its centre, whatever its size. */
private fun DrawScope.inUnits(draw: DrawScope.() -> Unit) {
    val unit = size.minDimension / UNITS
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(unit, unit, Offset.Zero)
    }) { draw() }
}

/** Twelve slender petals around the mark and, between them, twelve short buds. */
private fun DrawScope.drawPetals(art: EmblemArt, tones: EmblemColors) {
    repeat(PETALS) { i ->
        rotate(i * FULL_TURN / PETALS, Offset.Zero) { drawPath(art.petal, tones.ornament) }
        rotate((i + 0.5f) * FULL_TURN / PETALS, Offset.Zero) { drawPath(art.bud, tones.ornament) }
    }
}

/** A fine circle around the rosette and a ring of dots beyond it, between the petals' tips. */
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
    val petal = almond(foot = 72f, length = 40f, halfWidth = 10f)
    val bud = almond(foot = 74f, length = 18f, halfWidth = 6f)
    val mark = Path().apply { pathsOf(markVector).forEach { addPath(it) } }
}

/** A pointed petal on the axis that points up, from radius [foot] outwards. */
private fun almond(foot: Float, length: Float, halfWidth: Float): Path =
    Path().apply {
        moveTo(0f, -foot)
        for (side in listOf(1f, -1f)) {
            for (i in 1..ALMOND_STEPS) {
                val t = if (side > 0) i.toFloat() / ALMOND_STEPS else 1f - i.toFloat() / ALMOND_STEPS
                lineTo(side * halfWidth * sin(PI.toFloat() * t), -foot - length * t)
            }
        }
        close()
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
private const val MILLIS_PER_SECOND = 1000f

private const val PETALS = 12
private const val ALMOND_STEPS = 24
private const val DOTS = 24
private const val RING_RADIUS = 120f
private const val RING_WIDTH = 0.9f
private const val DOT_RADIUS = 130f
private const val DOT_SIZE = 1.8f

/** The mark's radius in the emblem, and in the 64-unit grid of its drawable. */
private const val MARK_RADIUS = 64f
private const val MARK_GRID_RADIUS = 32f
private const val STEAM_INSET = 0.5f

/** Its colours run from light at the upper left to shade at the lower right, as in the app icon. */
private val MarkLight = Offset(12f, 4f)
private val MarkShade = Offset(52f, 61.33f)

/** Seconds a whole turn takes: slow enough to calm, quick enough to see that it lives. */
private const val PETALS_TURN = 90f
private const val DOTS_TURN = 180f

/** The rosette shrinks by this share at most, and back, once in [BREATH_SECONDS]. */
private const val BREATH = 0.025f
private const val BREATH_SECONDS = 8f

private const val GRAIN_SEED = 7
private const val GRAIN_TILE = 128
private const val GRAIN_DENSITY = 0.18f
private const val GRAIN_MIN = 0.25f
private const val GRAIN_MAX = 0.6f
