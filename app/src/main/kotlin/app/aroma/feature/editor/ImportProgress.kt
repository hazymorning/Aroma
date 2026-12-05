package app.aroma.feature.editor

import android.content.res.Resources
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.data.importer.ImportStep
import app.aroma.ui.components.ButtonProgress
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.tabular
import kotlinx.coroutines.delay

/** Steps and elapsed time in place of the import button, so a slow import never looks frozen. */
@Composable
internal fun ImportProgress(job: ImportJob?, modifier: Modifier = Modifier) =
    WorkProgress(job?.steps.orEmpty(), job?.startedAt, stringResource(R.string.import_running), modifier)

/**
 * Progress for any step-reporting work, showing [waiting] until the first step arrives.
 * Starts as tall as the button it replaces and grows a line per step.
 */
@Composable
internal fun WorkProgress(steps: List<ImportStep>, startedAt: Long?, waiting: String, modifier: Modifier = Modifier) {
    val phases = remember(steps) { progressOf(steps) }
    val lines =
        if (phases.isEmpty()) {
            listOf(Line(waiting, done = false))
        } else {
            phases.mapIndexed { index, phase ->
                val done = index < phases.lastIndex
                Line(stringResource(if (done) phase.done else phase.running), done)
            }
        }
    // Lines present when the progress replaces the button appear at once; later lines expand in.
    val atOnce = remember { lines.size }
    Column(
        modifier
            .clip(AromaTheme.shapes.grown)
            .background(AromaTheme.tonalFill)
            .padding(horizontal = BoxPadding, vertical = LineInset),
    ) {
        lines.forEachIndexed { index, line ->
            key(index) {
                val shown = remember { MutableTransitionState(index < atOnce).apply { targetState = true } }
                AnimatedVisibility(shown, enter = expandVertically(Motion.state()) + fadeIn(Motion.state())) {
                    ProgressLine(line, clock = startedAt.takeIf { index == 0 })
                }
            }
        }
    }
}

private data class Line(val text: String, val done: Boolean)

@Composable
private fun ProgressLine(line: Line, clock: Long?) {
    val ink by animateColorAsState(
        if (line.done) AromaTheme.colors.inkSecondary else AromaTheme.colors.ink,
        Motion.state(),
        label = "progressInk",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = LineHeight)
            // Keeps spacing when large text wraps the label onto two lines.
            .padding(vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(line.done, animationSpec = Motion.state(), label = "progressMark") { done ->
            if (done) {
                Icon(
                    painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = AromaTheme.colors.accent,
                    modifier = Modifier.size(Glyph.control),
                )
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
                // Only the running step is announced; done steps and the ticking clock stay silent.
                modifier = if (line.done) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (clock != null) {
            Spacer(Modifier.width(Space.s12))
            Elapsed(clock)
        }
    }
}

/** An ingredient row's height; with [LineInset] above and below, one line matches a button. */
private val LineHeight = Space.s40
private val LineInset = Space.s4

/** Formatted like the notification's chronometer. */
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

/** User-facing import step, shared by every import source, with its [running] and [done] labels. */
internal enum class ImportPhase(
    @param:StringRes val running: Int,
    @param:StringRes val done: Int,
) {
    Post(R.string.add_progress_reading_post, R.string.add_progress_reading_post_done),
    Server(R.string.add_progress_server, R.string.add_progress_server_done),
    Page(R.string.add_progress_page, R.string.add_progress_page_done),
    Reading(R.string.add_progress_reading, R.string.add_progress_reading_done),
    Photos(R.string.add_progress_photos, R.string.add_progress_photos_done),
    Translating(R.string.add_progress_translating, R.string.add_progress_translating_done),
    Saving(R.string.add_progress_saving, R.string.add_progress_saving_done),
    Photo(R.string.add_progress_photo, R.string.add_progress_photo_done),
}

internal fun ImportStep.phase(): ImportPhase =
    when (this) {
        ImportStep.ReadingPost -> ImportPhase.Post
        ImportStep.ToServer -> ImportPhase.Server
        ImportStep.LoadingPage -> ImportPhase.Page
        ImportStep.ReadingRecipe -> ImportPhase.Reading
        ImportStep.ReadingPhotos -> ImportPhase.Photos
        ImportStep.Translating -> ImportPhase.Translating
        ImportStep.Saving -> ImportPhase.Saving
        ImportStep.AddingPhoto -> ImportPhase.Photo
    }

/** Phases for [steps] with consecutive repeats collapsed; the last phase is still running. */
internal fun progressOf(steps: List<ImportStep>): List<ImportPhase> =
    steps.map { it.phase() }.fold(mutableListOf()) { lines, phase -> lines.apply { if (lastOrNull() != phase) add(phase) } }

/** The running step's label for the notification, or null before the first step. */
internal fun List<ImportStep>.doing(resources: Resources): String? = progressOf(this).lastOrNull()?.let { resources.getString(it.running) }
