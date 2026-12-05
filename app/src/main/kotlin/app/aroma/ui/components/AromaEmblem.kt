package app.aroma.ui.components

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Aroma's mark at the heart of a mandala: a frame, an outer and an inner flower turn behind the still
 * mark and its collar of leaves, each at its own pace, while [turning] and the system's animations are on.
 */
@Composable
fun AromaEmblem(turning: Boolean, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val tones = if (colors.isDark) DarkEmblem else LightEmblem
    val art = remember { EmblemArt() }
    val still = reducedMotion()
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(turning, still) {
        if (!turning || still) return@LaunchedEffect
        val from = seconds.floatValue
        val start = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { seconds.floatValue = from + (it - start) / MILLIS_PER_SECOND }
    }
    Box(modifier.aspectRatio(1f)) {
        Disc({ -turned(seconds.floatValue, FRAME_TURN) }) { drawFrame(art, tones) }
        Disc({ turned(seconds.floatValue, OUTER_TURN) }) { drawOuterFlower(art, tones) }
        Disc({ turned(seconds.floatValue, INNER_TURN) }) { drawInnerFlower(art, tones) }
        Canvas(Modifier.matchParentSize()) { inUnits { drawMark(art, colors.accent, tones.engrave) } }
    }
}

/** One disc, drawn once and turned as a layer by [rotation] degrees, read while drawing so turning composes nothing. */
@Composable
private fun BoxScope.Disc(rotation: () -> Float, draw: DrawScope.() -> Unit) {
    Canvas(Modifier.matchParentSize().graphicsLayer { rotationZ = rotation() }) { inUnits(draw) }
}

/** Degrees turned clockwise after [seconds] at a whole turn every [secondsPerTurn]. */
private fun turned(seconds: Float, secondsPerTurn: Float): Float = FULL_TURN * (seconds / secondsPerTurn % 1f)

/** Draws in the emblem's grid of 300 units around its centre, whatever its size. */
private fun DrawScope.inUnits(draw: DrawScope.() -> Unit) {
    val unit = size.minDimension / UNITS
    withTransform({
        translate(size.width / 2, size.height / 2)
        scale(unit, unit, Offset.Zero)
    }) { draw() }
}

/** A narrow band between two rules with a twisted cord in it, and a row of pearls outside, in tones close to the page. */
private fun DrawScope.drawFrame(art: EmblemArt, tones: EmblemColors) {
    drawCircle(tones.frameFill, radius = 133f, center = Offset.Zero, style = Stroke(8f))
    art.cord.forEach { drawPath(it, tones.frameLine, style = Stroke(0.4f)) }
    drawCircle(tones.frameLine, radius = 129f, center = Offset.Zero, style = Stroke(0.8f))
    drawCircle(tones.frameLine, radius = 137f, center = Offset.Zero, style = Stroke(0.8f))
    pearls(143f, 48, 0.8f, tones.framePearl, turn = 0f)
}

/** Twelve tall gold petals with an echo each, line-only petals between them, and a pearl beyond each of those. */
private fun DrawScope.drawOuterFlower(art: EmblemArt, tones: EmblemColors) {
    drawPath(art.between, tones.goldFaint, style = Stroke(0.45f))
    drawPath(art.betweenEcho, tones.goldFaint, style = Stroke(0.3f))
    pearls(120.5f, 12, 1.1f, tones.goldLine, turn = 0.5f)
    val gold = Brush.radialGradient(0.57f to tones.goldFoot, 1f to tones.goldTip, center = Offset.Zero, radius = 108f)
    flower(art.outer, gold, tones.goldLine, 0.6f, art.outerEchoes)
}

/** Twelve sage petals with two echoes each, half a petal on from the outer flower's. */
private fun DrawScope.drawInnerFlower(art: EmblemArt, tones: EmblemColors) {
    val sage =
        Brush.radialGradient(
            0f to tones.sageCentre,
            0.5f to tones.sageRim,
            0.69f to tones.sageFoot,
            1f to tones.sageTip,
            center = Offset.Zero,
            radius = 78f,
        )
    flower(art.inner, sage, tones.sageLine, 0.65f, art.innerEchoes)
}

private fun DrawScope.flower(
    outline: Path,
    fill: Brush,
    line: Color,
    edge: Float,
    echoes: List<Path>,
) {
    drawPath(outline, fill)
    drawPath(outline, line, style = Stroke(edge, join = StrokeJoin.Round))
    echoes.forEach { drawPath(it, line, style = Stroke(ECHO_WIDTH)) }
}

private fun DrawScope.pearls(
    radius: Float,
    count: Int,
    size: Float,
    color: Color,
    turn: Float,
) {
    repeat(count) { i -> drawCircle(color, radius = size, center = point(radius, (turn + i) / count * TAU)) }
}

/** The still middle: a collar of twelve leaves on the rim, then the mark with its double rim and engraved lines. */
private fun DrawScope.drawMark(art: EmblemArt, mark: Color, engrave: Color) {
    repeat(COLLAR) { i ->
        rotate(i * FULL_TURN / COLLAR, Offset.Zero) {
            drawPath(art.collarLeaf, mark)
            drawPath(art.collarVein, engrave, style = Stroke(0.55f, cap = StrokeCap.Round))
        }
    }
    scale(MARK_SCALE, MARK_SCALE, Offset.Zero) {
        drawCircle(mark, radius = 31.2f, center = Offset.Zero, style = Stroke(1.6f))
        drawCircle(mark, radius = 28.7f, center = Offset.Zero, style = Stroke(0.5f))
        drawPath(art.swirl, mark)
        drawPath(art.leaf, mark)
        art.markVeins.forEach { drawPath(it, engrave, style = Stroke(0.6f, cap = StrokeCap.Round)) }
    }
}

/** The emblem's lines in its own units, each a radius as a function of the angle; made once. */
private class EmblemArt {
    val cord = listOf(trace { a -> 133f + 2.5f * sin(60 * a) }, trace { a -> 133f - 2.5f * sin(60 * a) })
    val between = trace(petals(12, 70f, 46f, 0.5f))
    val betweenEcho = trace(petals(12, 70f, 46f, 0.5f, 0.8f))
    val outer = outline(petals(12, 62f, 46f, 0f))
    val outerEchoes = listOf(trace(petals(12, 62f, 46f, 0f, 0.8f)))
    val inner = outline(petals(12, 54f, 24f, 0.5f))
    val innerEchoes = listOf(0.78f, 0.56f).map { trace(petals(12, 54f, 24f, 0.5f, it)) }
    val collarLeaf = leaf(39f, 15f)
    val collarVein =
        Path().apply {
            moveTo(0f, -39f - 15f * 0.16f)
            lineTo(0f, -39f - 15f * 0.84f)
        }
    val swirl = svg(SWIRL)
    val leaf = svg(LEAF)
    val markVeins = listOf(svg(SWIRL_VEIN), svg(LEAF_VEIN))
}

/** Where an angle lies in one of [n] equal sectors: 0 on its axis, -1 and 1 at its edges; [turn] 0.5 puts an edge up. */
private fun sector(a: Float, n: Int, turn: Float): Float {
    var x = (a * n / TAU + 0.5f + turn) % 1f
    if (x < 0) x += 1f
    return x * 2 - 1
}

/** A petal across its sector: 1 at its pointed tip, 0 at its edges, its sides bulging. */
private fun petal(u: Float): Float = cos(PETAL_BULGE + (PI.toFloat() / 2 - PETAL_BULGE) * abs(u)) / cos(PETAL_BULGE)

/** The edge of [n] petals standing on a circle at [foot], [height] tall; a [size] below 1 is the smaller petal inside each. */
private fun petals(
    n: Int,
    foot: Float,
    height: Float,
    turn: Float,
    size: Float = 1f,
): (Float) -> Float? =
    { a ->
        val u = sector(a, n, turn)
        val width = size.pow(PETAL_NARROWING)
        if (abs(u) <= width) foot + height * size * petal(u / width) else null
    }

/** Angles run clockwise from straight up. */
private fun point(radius: Float, angle: Float): Offset = Offset(radius * sin(angle), -radius * cos(angle))

/** A closed shape whose edge follows [radius] once around. */
private fun outline(radius: (Float) -> Float?): Path =
    Path().apply {
        for (i in 0 until STEPS) {
            val a = i.toFloat() / STEPS * TAU
            val p = point(radius(a) ?: 0f, a)
            if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
        }
        close()
    }

/** A line that follows [radius] once around, lifting the pen where it has none. */
private fun trace(radius: (Float) -> Float?): Path =
    Path().apply {
        var down = false
        for (i in 0..STEPS) {
            val a = i.toFloat() / STEPS * TAU
            val r = radius(a)
            if (r == null) {
                down = false
            } else {
                val p = point(r, a)
                if (down) lineTo(p.x, p.y) else moveTo(p.x, p.y)
                down = true
            }
        }
    }

/** A leaf in the shape of the mark's own, its foot at [foot] on the axis that points up, [length] long. */
private fun leaf(foot: Float, length: Float): Path {
    val w = length * LEAF_WIDTH

    fun y(v: Float) = -foot - length * v
    return Path().apply {
        moveTo(0f, y(0f))
        cubicTo(w, y(0.06f), w, y(0.5f), 0f, y(1f))
        cubicTo(-w, y(0.5f), -w, y(0.06f), 0f, y(0f))
        close()
    }
}

private fun svg(path: String): Path = PathParser().parsePathString(path).toPath()

private const val UNITS = 300f
private const val STEPS = 1440
private const val TAU = (2 * PI).toFloat()
private const val FULL_TURN = 360f
private const val MILLIS_PER_SECOND = 1000f
private const val COLLAR = 12
private const val ECHO_WIDTH = 0.36f
private const val MARK_SCALE = 1.25f
private const val PETAL_BULGE = 0.45f
private const val PETAL_NARROWING = 0.6f
private const val LEAF_WIDTH = 0.396f

/** Seconds a turn takes: the frame against the clock, the flowers with it at different paces, so their petals drift past each other. */
private const val FRAME_TURN = 66f
private const val OUTER_TURN = 56f
private const val INNER_TURN = 48f

/** The mark's swirl and leaf, and the lines engraved along their middle, on its 64-unit grid around its centre. */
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
private const val SWIRL_VEIN =
    "M-1.51 4.97C-2.44 7.23 -5.16 7.82 -7.3 7.06C-8.34 6.69 -9.26 6.03 -9.98 5.2C-10.78 4.27 -11.33 3.13 -11.6 1.93" +
        "C-12.43 -1.79 -10.61 -5.56 -7.56 -7.7C-5.97 -8.82 -4.08 -9.48 -2.14 -9.67C0.14 -9.88 2.26 -9.43 4.34 -8.47"
private const val LEAF_VEIN = "M7.78 -11.18L16.35 -17.87"
