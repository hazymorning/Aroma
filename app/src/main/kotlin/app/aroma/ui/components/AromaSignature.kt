package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Aroma's mark and name, drawn as they come into view: the bowl's rim goes round, the swirl curls
 * in, its leaf unfolds and the name rises letter by letter. Then, while it is in view, the leaf
 * sways and a breath of aroma rises off the bowl. A tap draws it once more.
 */
@Composable
fun AromaSignature(modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val markVector = ImageVector.vectorResource(R.drawable.aroma_mark_reduced)
    val nameVector = ImageVector.vectorResource(R.drawable.aroma_wordmark)
    val art = remember(markVector, nameVector) { SignatureArt(pathsOf(markVector), pathsOf(nameVector)) }
    val drawn = remember { Animatable(0f) }
    val idle = remember { mutableFloatStateOf(0f) }
    var inView by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val draw = { scope.launch { drawn.animateTo(1f, tween(DRAW_MILLIS, easing = LinearEasing)) } }
    LaunchedEffect(inView) { if (inView && drawn.value == 0f) draw() }
    // The idle motion runs only while it is seen, so the page asks for no frames it does not show.
    LaunchedEffect(inView, drawn.isRunning) {
        if (!inView || drawn.isRunning || drawn.value < 1f) return@LaunchedEffect
        val from = idle.floatValue
        val start = withInfiniteAnimationFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { idle.floatValue = from + (it - start) }
    }
    val name = stringResource(R.string.app_name)
    Canvas(
        modifier
            .size(Width, Height)
            .onGloballyPositioned { coordinates ->
                inView = coordinates.boundsInWindow().height >= coordinates.size.height * SEEN_SHARE
            }.pointerInput(Unit) {
                detectTapGestures {
                    scope.launch {
                        drawn.snapTo(0f)
                        draw()
                    }
                }
            }.semantics { contentDescription = name },
    ) {
        drawSignature(art, drawn.value * DRAW_MILLIS, idle.floatValue, colors.accent, colors.inkTertiary)
    }
}

/** The paths of [vector] in its viewport, each moved as its groups move it. */
private fun pathsOf(vector: ImageVector): List<Path> {
    val paths = mutableListOf<Path>()

    fun walk(group: VectorGroup, offset: Offset) {
        val moved = offset + Offset(group.translationX, group.translationY)
        group.forEach { node ->
            when (node) {
                is VectorPath -> {
                    paths +=
                        node.pathData
                            .toPath()
                            .apply { fillType = node.pathFillType }
                            .also { it.translate(moved) }
                }

                is VectorGroup -> {
                    walk(node, moved)
                }
            }
        }
    }
    walk(vector.root, Offset.Zero)
    return paths
}

/** The mark's swirl and leaf and the name's letters, with what drawing the swirl by pen takes. */
private class SignatureArt(mark: List<Path>, val letters: List<Path>) {
    val swirl: Path = mark[1]
    val leaf: Path = mark[2]
    private val measure =
        PathMeasure().apply {
            val line =
                Path().apply {
                    moveTo(SwirlLine[0], SwirlLine[1])
                    for (i in 2 until SwirlLine.size step 2) lineTo(SwirlLine[i], SwirlLine[i + 1])
                }
            setPath(line, forceClosed = false)
        }
    private val pen =
        android.graphics.Paint().apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = PEN_WIDTH
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
    private val run = Path()
    private val covered = android.graphics.Path()

    /** The ground a broad pen covers running along the swirl's middle, as far as [share] of it. */
    fun penned(share: Float): Path {
        run.reset()
        measure.getSegment(0f, measure.length * share, run, startWithMoveTo = true)
        covered.reset()
        pen.getFillPath(run.asAndroidPath(), covered)
        return covered.asComposePath()
    }
}

/** The signature [millis] into its drawing and [idleMillis] into its rest: the rim and the name quiet, the swirl and the leaf in sage. */
private fun DrawScope.drawSignature(
    art: SignatureArt,
    millis: Float,
    idleMillis: Float,
    accent: Color,
    quiet: Color,
) {
    val markSize = MarkSize.toPx()
    val markLeft = (size.width - markSize) / 2
    val markTop = WispRoom.toPx()
    val unit = markSize / MARK_VIEWPORT
    val settled = millis >= DRAW_MILLIS
    val calm = if (settled) phase(idleMillis, 0f, CALM_MILLIS, Ease) else 0f
    if (settled) drawAroma(idleMillis, calm, Offset(size.width / 2, markTop), accent)
    translate(markLeft, markTop) {
        scale(unit, unit, pivot = Offset.Zero) {
            val rim = phase(millis, 0f, RIM_MILLIS, Ease)
            if (rim > 0f) {
                drawArc(
                    color = quiet,
                    startAngle = -90f,
                    sweepAngle = 360f * rim,
                    useCenter = false,
                    topLeft = Offset(MARK_CENTRE - RIM_RADIUS, MARK_CENTRE - RIM_RADIUS),
                    size = Size(RIM_RADIUS * 2, RIM_RADIUS * 2),
                    style = Stroke(RIM_WIDTH, cap = if (rim < 1f) StrokeCap.Round else StrokeCap.Butt),
                )
            }
            val swirl = phase(millis, SWIRL_START, SWIRL_MILLIS, Ease)
            when {
                swirl >= 1f -> drawPath(art.swirl, accent)

                // The swirl shows where a broad pen along its middle has passed, so it keeps its own shape as it comes.
                swirl > 0f -> clipPath(art.penned(swirl)) { drawPath(art.swirl, accent) }
            }
            val leaf = phase(millis, LEAF_START, LEAF_MILLIS, Unfold)
            if (leaf > 0f) {
                val sway = LEAF_SWAY * calm * sin(2 * PI * idleMillis / SWAY_MILLIS).toFloat()
                withTransform({
                    rotate(LEAF_TURN * (1f - leaf) + sway, LeafBase)
                    scale(leaf, leaf, LeafBase)
                }) {
                    drawPath(art.leaf, accent, alpha = phase(millis, LEAF_START, LEAF_MILLIS / 2, LinearEasing))
                }
            }
        }
    }
    drawName(art.letters, millis, markTop + markSize + NameGap.toPx(), quiet)
}

/** The name under the mark, its letters fading in and rising into place one after the other. */
private fun DrawScope.drawName(letters: List<Path>, millis: Float, top: Float, ink: Color) {
    val unit = NameHeight.toPx() / NAME_VIEWPORT_HEIGHT
    val left = (size.width - NAME_VIEWPORT_WIDTH * unit) / 2
    val rise = LetterRise.toPx()
    letters.forEachIndexed { index, letter ->
        val shown = phase(millis, NAME_START + index * LETTER_STEP, LETTER_MILLIS, Ease)
        if (shown > 0f) {
            translate(left, top + rise * (1f - shown)) {
                scale(unit, unit, pivot = Offset.Zero) { drawPath(letter, ink, alpha = shown) }
            }
        }
    }
}

/** Three wisps rising off the bowl's rim at [rim], each fading in and out as it goes, one after the other. */
private fun DrawScope.drawAroma(idleMillis: Float, calm: Float, rim: Offset, accent: Color) {
    val length = WispLength.toPx()
    val travel = WispTravel.toPx()
    val sway = WispSway.toPx()
    repeat(WISPS) { wisp ->
        val age = ((idleMillis / WISP_MILLIS) + wisp / WISPS.toFloat()) % 1f
        val bottom = rim.y - WispStart.toPx() - travel * age
        val x = rim.x + (wisp - 1) * WispSpacing.toPx()
        val path =
            Path().apply {
                for (step in 0..WISP_STEPS) {
                    val along = step / WISP_STEPS.toFloat()
                    val point = Offset(x + sway * sin(2 * PI * (along + age + wisp * 0.3)).toFloat(), bottom - length * along)
                    if (step == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                }
            }
        val strength = WISP_ALPHA * calm * sin(PI * age).toFloat()
        drawPath(
            path,
            Brush.verticalGradient(
                0f to accent.copy(alpha = 0f),
                0.5f to accent.copy(alpha = strength),
                1f to accent.copy(alpha = 0f),
                startY = bottom,
                endY = bottom - length,
            ),
            style = Stroke(WispWidth.toPx(), cap = StrokeCap.Round),
        )
    }
}

/** How far [millis] has come through the part from [start] lasting [duration], from 0 to 1, eased. */
private fun phase(millis: Float, start: Float, duration: Float, easing: Easing): Float =
    easing.transform(((millis - start) / duration).coerceIn(0f, 1f))

private val Ease = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

/** Past its size a little, and back, as a leaf unfolds. */
private val Unfold = CubicBezierEasing(0.34f, 1.45f, 0.64f, 1f)

private val Width = 120.dp
private val WispRoom = 24.dp
private val MarkSize = 56.dp
private val NameGap = 14.dp
private val NameHeight = 20.dp
private val Height = WispRoom + MarkSize + NameGap + NameHeight
private val LetterRise = 6.dp
private val WispStart = 2.dp
private val WispLength = 12.dp
private val WispTravel = 10.dp
private val WispSway = 1.5.dp
private val WispSpacing = 7.dp
private val WispWidth = 1.dp

/** How much of it must be on screen before it is drawn. */
private const val SEEN_SHARE = 0.6f

private const val DRAW_MILLIS = 2600
private const val RIM_MILLIS = 1100f
private const val SWIRL_START = 450f
private const val SWIRL_MILLIS = 1150f
private const val LEAF_START = 1350f
private const val LEAF_MILLIS = 700f
private const val NAME_START = 1500f
private const val LETTER_STEP = 90f
private const val LETTER_MILLIS = 520f
private const val CALM_MILLIS = 1200f
private const val SWAY_MILLIS = 5200f
private const val WISP_MILLIS = 4200f
private const val WISPS = 3
private const val WISP_STEPS = 12
private const val WISP_ALPHA = 0.45f

/** The leaf's turn as it unfolds and its sway after, in degrees. */
private const val LEAF_TURN = -28f
private const val LEAF_SWAY = 4f

/** The mark's drawing, in the units of its 64 by 64 viewport: the rim's middle and width, and the pen that draws the swirl. */
private const val MARK_VIEWPORT = 64f
private const val MARK_CENTRE = 32f
private const val RIM_RADIUS = 30.21f
private const val RIM_WIDTH = 3.58f
private const val PEN_WIDTH = 8f

/** Where the leaf meets the swirl, which it unfolds and sways from. */
private val LeafBase = Offset(37.6f, 22.3f)

/** The name's viewport. */
private const val NAME_VIEWPORT_WIDTH = 618.15f
private const val NAME_VIEWPORT_HEIGHT = 147.06f

/** The middle of the swirl, from the end of its tail to the heart of its curl, as x and y in turn. */
private val SwirlLine =
    floatArrayOf(
        44.2f,
        31.5f,
        43.1f,
        30.5f,
        41.9f,
        28.8f,
        40.7f,
        27.0f,
        39.1f,
        25.4f,
        37.2f,
        24.2f,
        35.1f,
        23.4f,
        33.0f,
        22.9f,
        30.8f,
        22.8f,
        28.7f,
        23.1f,
        26.6f,
        23.8f,
        24.8f,
        24.9f,
        23.3f,
        26.4f,
        22.2f,
        28.1f,
        21.5f,
        30.0f,
        21.2f,
        32.0f,
        21.6f,
        34.0f,
        22.4f,
        35.7f,
        23.7f,
        37.1f,
        25.3f,
        38.0f,
        27.1f,
        38.2f,
        28.6f,
        37.6f,
        29.5f,
        36.5f,
        29.5f,
        35.7f,
    )
