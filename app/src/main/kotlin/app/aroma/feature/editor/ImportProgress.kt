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
import app.aroma.data.remote.MealieStep
import app.aroma.data.remote.MealieWords
import app.aroma.ui.components.ButtonProgress
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.tabular
import kotlinx.coroutines.delay

/**
 * How far an import has come, in the place of the button that started it: its steps one under the
 * other as they come, each one done ticked off and the one under way beside a spinner, and the time
 * it has taken, so a slow import never looks like a frozen screen. [job] is null for the moment
 * before the import exists.
 */
@Composable
internal fun ImportProgress(job: ImportJob?, modifier: Modifier = Modifier) =
    WorkProgress(job?.steps.orEmpty(), job?.startedAt, stringResource(R.string.import_running), modifier)

/**
 * The same for any work of Mealie's AI on the way, such as reworking a recipe: its [steps] in Aroma's
 * words, [waiting] until the first is reported, and the time since [startedAt] at the end of the first
 * line. It starts one line tall, as large as the button it takes the place of, and grows a line for
 * each step that follows.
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
    // The lines there as the progress takes the button's place stand at once; those that follow open their room.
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

/** A line of the progress: what a step does or did, and whether it is [done]. */
private data class Line(val text: String, val done: Boolean)

/** A step done, ticked off in second ink, or the one under way beside a spinner; the first line ends in the [clock]. */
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
            // Words that take two lines, as large text makes them, keep air above and below.
            .padding(vertical = Space.s8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The tick fades in where the spinner fades out.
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
                // The step under way is announced as it comes; the steps done and the clock are not.
                modifier = if (line.done) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (clock != null) {
            Spacer(Modifier.width(Space.s12))
            Elapsed(clock)
        }
    }
}

/** A line of the progress is as tall as an ingredient's; one with the room around it is as tall as a button. */
private val LineHeight = Space.s40
private val LineInset = Space.s4

/** The time since [startedAt], in the format of a notification's clock. */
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

/**
 * A step of an import as Aroma tells it, the same for any way in: in its [running] words while it is
 * under way, in its [done] words once it is.
 */
internal enum class ImportPhase(
    @param:StringRes val running: Int,
    @param:StringRes val done: Int,
) {
    Post(R.string.add_progress_reading_post, R.string.add_progress_reading_post_done),
    Page(R.string.add_progress_page, R.string.add_progress_page_done),
    Video(R.string.add_progress_video, R.string.add_progress_video_done),
    Listening(R.string.add_progress_listening, R.string.add_progress_listening_done),
    Reading(R.string.add_progress_reading, R.string.add_progress_reading_done),
    Photos(R.string.add_progress_photos, R.string.add_progress_photos_done),
    Composing(R.string.add_progress_composing, R.string.add_progress_composing_done),
    Translating(R.string.add_progress_translating, R.string.add_progress_translating_done),
    Linking(R.string.add_progress_linking, R.string.add_progress_linking_done),
    Filing(R.string.add_progress_filing, R.string.add_progress_filing_done),
    Saving(R.string.add_progress_saving, R.string.add_progress_saving_done),
    Photo(R.string.add_progress_photo, R.string.add_progress_photo_done),

    /** Mealie works on the recipe and has not said on what yet. */
    Waiting(R.string.add_progress_waiting, R.string.add_progress_waiting),

    /** The connection dropped while Mealie worked; Aroma waits for the recipe to turn up. */
    StillWorking(R.string.add_progress_still_working, R.string.add_progress_still_working),
    ;

    /** A phase that only waits, which the step that follows takes the place of. */
    val waits: Boolean get() = this == Waiting || this == StillWorking
}

/** The phase [this] step is in; null for words of Mealie's that Aroma does not know, which leave the phase as it was. */
internal fun ImportStep.phase(): ImportPhase? =
    when (this) {
        ImportStep.ReadingPost -> ImportPhase.Post
        ImportStep.Waiting -> ImportPhase.Waiting
        is ImportStep.Server -> MealieWords.step(message)?.phase
        ImportStep.Saving -> ImportPhase.Saving
        ImportStep.StillWorking -> ImportPhase.StillWorking
        ImportStep.AddingPhoto -> ImportPhase.Photo
    }

private val MealieStep.phase: ImportPhase
    get() =
        when (this) {
            MealieStep.FetchingPage -> ImportPhase.Page
            MealieStep.ReadingRecipe -> ImportPhase.Reading
            MealieStep.ReadingPhotos -> ImportPhase.Photos
            MealieStep.DownloadingVideo -> ImportPhase.Video
            MealieStep.Transcribing -> ImportPhase.Listening
            MealieStep.Building -> ImportPhase.Composing
            MealieStep.Translating -> ImportPhase.Translating
            MealieStep.LinkingSteps -> ImportPhase.Linking
            MealieStep.Organizing -> ImportPhase.Filing
            MealieStep.DownloadingImage -> ImportPhase.Photo
        }

/**
 * The lines the progress shows for [steps], in order, the last one under way: a step reported again
 * stays one line, and a line that only waits gives its place to the step that follows.
 */
internal fun progressOf(steps: List<ImportStep>): List<ImportPhase> {
    val lines = mutableListOf<ImportPhase>()
    steps.mapNotNull { it.phase() }.forEach { phase ->
        when {
            lines.lastOrNull() == phase -> Unit
            lines.lastOrNull()?.waits == true -> lines[lines.lastIndex] = phase
            else -> lines += phase
        }
    }
    return lines
}

/** What the notification says the work is doing: the step under way, in Aroma's words; null before the first. */
internal fun List<ImportStep>.doing(resources: Resources): String? = progressOf(this).lastOrNull()?.let { resources.getString(it.running) }
