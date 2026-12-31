package app.aroma.ui.components

import android.content.res.Resources
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.data.sync.ImportStep
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.tabular
import kotlinx.coroutines.delay

/** A ring that turns for as long as something takes. */
@Composable
internal fun BusyRing(diameter: Dp, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val turn =
        rememberInfiniteTransition(label = "busyRing")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing)))
    val still = reducedMotion()
    Spacer(
        modifier.size(diameter).drawBehind {
            val stroke = Stroke(maxOf(size.width * RING, 2.dp.toPx()), cap = StrokeCap.Round)
            val ring = Size(size.width - stroke.width, size.height - stroke.width)
            val corner = Offset(stroke.width / 2, stroke.width / 2)
            val from = if (still) 0f else turn.value * FULL_TURN
            drawArc(colors.raised, 0f, FULL_TURN, false, corner, ring, style = stroke)
            drawArc(colors.accent, from - FULL_TURN / 4, HAND, false, corner, ring, style = stroke)
        },
    )
}

private const val RING = 0.045f
private const val HAND = 90f
private const val FULL_TURN = 360f
private const val TURN_MILLIS = 1400

/** What is being done, large, and below it what is done already. [beside] the ring all of it starts at the left. */
@Composable
internal fun WorkSteps(steps: List<ImportStep>, startedAt: Long?, waiting: String, beside: Boolean) {
    Column(horizontalAlignment = if (beside) Alignment.Start else Alignment.CenterHorizontally) {
        val lines = linesOf(steps, waiting)
        AnimatedContent(lines.last().text, transitionSpec = { fadeThrough() }, label = "workStep") { text ->
            Text(
                text,
                if (beside) AromaTheme.type.cardTitle else AromaTheme.type.feature,
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = if (beside) TextAlign.Start else TextAlign.Center,
            )
        }
        if (startedAt != null) Box(Modifier.padding(top = Space.s8)) { Elapsed(startedAt) }
        RowsInMotion(lines.dropLast(1), key = Line::text, Modifier.padding(top = Space.s12)) { line ->
            Row(Modifier.padding(top = Space.s4), verticalAlignment = Alignment.CenterVertically) {
                DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.ink, size = Glyph.meta)
                Text(line.text, AromaTheme.type.bodySmall, Modifier.padding(start = Space.s8))
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun linesOf(steps: List<ImportStep>, waiting: String): List<Line> =
    if (steps.isEmpty()) {
        listOf(Line(waiting, done = false))
    } else {
        steps.mapIndexed { index, step ->
            val done = index < steps.lastIndex
            Line(stringResource(if (done) step.labels.done else step.labels.running), done)
        }
    }

/** The same small, for a page that can be read in the meantime. */
@Composable
internal fun WorkProgress(steps: List<ImportStep>, startedAt: Long?, waiting: String, modifier: Modifier = Modifier) {
    val lines = linesOf(steps, waiting)
    val atOnce = remember { lines.size }
    Card(modifier, contentPadding = PaddingValues(horizontal = CardPadding, vertical = LineInset)) {
        lines.forEachIndexed { index, line ->
            key(index) {
                val shown = remember { MutableTransitionState(index < atOnce).apply { targetState = true } }
                AnimatedVisibility(shown, enter = Unfold) {
                    StepLine(line, clock = startedAt.takeIf { index == 0 })
                }
            }
        }
    }
}

private data class Line(val text: String, val done: Boolean)

@Composable
private fun StepLine(line: Line, clock: Long?) {
    val ink by animateColorAsState(
        if (line.done) AromaTheme.colors.inkSecondary else AromaTheme.colors.ink,
        Motion.state(),
        label = "progressInk",
    )
    Row(
        Modifier.fillMaxWidth().heightIn(min = LineHeight).padding(vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(line.done, animationSpec = Motion.state(), label = "progressMark") { done ->
            if (done) {
                DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.ink)
            } else {
                ButtonProgress(color = AromaTheme.colors.accent)
            }
        }
        Spacer(Modifier.width(Space.s12))
        AnimatedContent(
            targetState = line.text,
            transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) },
            label = "progressText",
            modifier = Modifier.weight(1f),
        ) { text ->
            Text(
                text = text,
                style = AromaTheme.type.label,
                color = ink,
                modifier = if (line.done) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (clock != null) {
            Spacer(Modifier.width(Space.s12))
            Elapsed(clock)
        }
    }
}

/** One line is as tall as the button whose place it takes, so nothing below moves when an import begins. */
private val LineHeight = 44.dp
private val LineInset = Space.s8

@Composable
private fun Elapsed(startedAt: Long) {
    val seconds by produceState(secondsSince(startedAt), startedAt) {
        while (true) {
            delay(1000 - (System.currentTimeMillis() - startedAt).mod(1000L))
            value = secondsSince(startedAt)
        }
    }
    Text(
        text = DateUtils.formatElapsedTime(seconds),
        style = AromaTheme.type.label.tabular(),
        color = AromaTheme.colors.inkSecondary,
    )
}

private fun secondsSince(startedAt: Long): Long = ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(0)

internal class StepLabels(
    @param:StringRes val running: Int,
    @param:StringRes val done: Int,
)

internal val ImportStep.labels: StepLabels
    get() =
        when (this) {
            ImportStep.ReadingPost -> StepLabels(R.string.add_progress_reading_post, R.string.add_progress_reading_post_done)
            ImportStep.ToServer -> StepLabels(R.string.add_progress_server, R.string.add_progress_server_done)
            ImportStep.LoadingPage -> StepLabels(R.string.add_progress_page, R.string.add_progress_page_done)
            ImportStep.ReadingRecipe -> StepLabels(R.string.add_progress_reading, R.string.add_progress_reading_done)
            ImportStep.ReadingPhotos -> StepLabels(R.string.add_progress_photos, R.string.add_progress_photos_done)
            ImportStep.Translating -> StepLabels(R.string.add_progress_translating, R.string.add_progress_translating_done)
            ImportStep.Saving -> StepLabels(R.string.add_progress_saving, R.string.add_progress_saving_done)
            ImportStep.AddingPhoto -> StepLabels(R.string.add_progress_photo, R.string.add_progress_photo_done)
        }

internal fun List<ImportStep>.doing(resources: Resources): String? = lastOrNull()?.let { resources.getString(it.labels.running) }
