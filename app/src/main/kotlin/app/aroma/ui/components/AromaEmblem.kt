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
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.graphics.vector.PathParser
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DarkEmblem
import app.aroma.ui.theme.EmblemColors
import app.aroma.ui.theme.LightEmblem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Aroma's mark in a medallion within a calm rosette, printed with a fine grain. While [turning] and the
 * system's animations are on, the petals turn slowly and breathe a little, and the ring of dots turns back.
 */
@Composable
fun AromaEmblem(turning: Boolean, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val tones = if (colors.isDark) DarkEmblem else LightEmblem
    val art = remember { EmblemArt() }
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
        Canvas(Modifier.matchParentSize()) { inUnits { drawMedallion(art, tones, colors.accent) } }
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

/** The petals' size after [seconds]: a slow, slight breath in and out. */
private fun breath(seconds: Float): Float = 1f - BREATH * (1f - cos(2 * PI.toFloat() * seconds / BREATH_SECONDS)) / 2

/** Draws in the emblem's grid of 300 units around its centre, whatever its size. */
private fun DrawScope.inUnits(draw: DrawScope.() -> Unit) {
    val unit = size.minDimension / UNITS
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(unit, unit, Offset.Zero)
    }) { draw() }
}

/** Twelve slender petals and, between them, twelve short buds. */
private fun DrawScope.drawPetals(art: EmblemArt, tones: EmblemColors) {
    repeat(PETALS) { i ->
        rotate(i * FULL_TURN / PETALS, Offset.Zero) { drawPath(art.petal, tones.petal) }
        rotate((i + 0.5f) * FULL_TURN / PETALS, Offset.Zero) { drawPath(art.bud, tones.bud) }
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

/** The medallion in the middle, with a fine rim, and the mark in it. */
private fun DrawScope.drawMedallion(art: EmblemArt, tones: EmblemColors, mark: Color) {
    drawCircle(tones.medallion, radius = MEDALLION_RADIUS, center = Offset.Zero)
    drawCircle(mark, radius = RIM_RADIUS, center = Offset.Zero, style = Stroke(RIM_WIDTH))
    withTransform({
        translate(MARK_OFFSET.x, MARK_OFFSET.y)
        scale(MARK_SCALE, MARK_SCALE, Offset.Zero)
    }) {
        drawPath(art.swirl, mark)
        drawPath(art.leaf, mark)
    }
}

/** The emblem's shapes in its own units; made once. */
private class EmblemArt {
    val petal = almond(foot = 44f, length = 60f, halfWidth = 11f)
    val bud = almond(foot = 46f, length = 26f, halfWidth = 7f)
    val swirl = PathParser().parsePathString(SWIRL).toPath()
    val leaf = PathParser().parsePathString(LEAF).toPath()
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
private const val RING_RADIUS = 116f
private const val RING_WIDTH = 0.9f
private const val DOT_RADIUS = 126f
private const val DOT_SIZE = 1.8f
private const val MEDALLION_RADIUS = 40f
private const val RIM_RADIUS = 36f
private const val RIM_WIDTH = 1.2f
private const val MARK_SCALE = 1.15f
private val MARK_OFFSET = Offset(-1.5f, 2.5f)

/** Seconds a whole turn takes: slow enough to calm, quick enough to see that it lives. */
private const val PETALS_TURN = 90f
private const val DOTS_TURN = 180f

/** The petals shrink by this share at most, and back, once in [BREATH_SECONDS]. */
private const val BREATH = 0.025f
private const val BREATH_SECONDS = 8f

private const val GRAIN_SEED = 7
private const val GRAIN_TILE = 128
private const val GRAIN_DENSITY = 0.18f
private const val GRAIN_MIN = 0.25f
private const val GRAIN_MAX = 0.6f

/** The mark's swirl and leaf on its 64-unit grid around its centre. */
private const val SWIRL =
    "M-14.35 0.16C-14.34 2.98 -13.19 5.8 -11.04 7.66C-8.93 9.48 -5.9 10.27 -3.25 9.19C-2.39 8.84 -1.6 8.29 -1 7.57" +
        "C-0.09 6.46 0.41 4.82 -0.24 3.46C-0.39 3.16 -0.6 2.83 -0.89 2.65C-1.06 2.55 -1.27 2.5 -1.47 2.53" +
        "C-2.11 2.61 -2.22 3.24 -2.51 3.71C-2.7 4.02 -2.95 4.3 -3.24 4.52C-4.76 5.68 -6.82 5.01 -7.98 3.68" +
        "C-8.64 2.91 -9.05 1.93 -9.19 0.92C-9.63 -2.21 -7.65 -5.13 -4.96 -6.56C-1.05 -8.65 3.74 -7.68 7.02 -4.88" +
        "C8.05 -4 8.93 -2.95 9.63 -1.8C9.84 -1.46 10.03 -1.11 10.21 -0.75C10.33 -0.52 10.45 -0.14 10.61 0.05" +
        "C11.03 0.54 11.85 0.32 11.97 -0.31C12.07 -0.81 11.38 -2.7 11.15 -3.23C9.91 -6.15 7.67 -8.61 4.87 -10.12" +
        "C-1.11 -13.35 -8.88 -11.79 -12.57 -5.9C-13.71 -4.1 -14.35 -1.98 -14.35 0.16Z"
private const val LEAF =
    "M18.37 -19.45C17.31 -19.73 16.17 -19.73 15.08 -19.67C12.31 -19.54 9.24 -19.02 7.13 -17.08" +
        "C5.57 -15.65 4.77 -13.39 5.15 -11.28C5.24 -10.75 5.4 -10.2 5.71 -9.75C6.03 -9.29 6.49 -8.98 6.99 -8.75" +
        "C8.59 -8.03 10.48 -8.21 12.02 -8.98C14.74 -10.35 16.42 -13.46 17.48 -16.19C17.81 -17.03 18.28 -18.24 18.36 -19.12" +
        "C18.42 -19.71 18.35 -19.17 18.37 -19.45Z"
