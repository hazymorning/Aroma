package app.aroma.feature.cook

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.ShownStep
import app.aroma.data.formatDuration
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.IngredientChecks
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.NamingText
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.TallButtonHeight
import app.aroma.ui.components.Text
import app.aroma.ui.components.fittedStyle
import app.aroma.ui.components.heightOf
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.components.softEdges
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TABULAR
import app.aroma.ui.theme.WindowLayout
import app.aroma.ui.theme.WindowWidth

/** Tablets stand further away than a phone in the hand, so the steps are larger there. */
internal val WindowLayout.largeSteps: Boolean get() = width >= WindowWidth.Medium && !shortHeight

/** A phone on its side has no height to spare for a bar below the steps. */
internal val WindowLayout.turnsInHead: Boolean get() = width >= WindowWidth.Medium && shortHeight

/** Without that bar the page reaches down to the edge of the window. */
@Composable
internal fun Modifier.aboveSystemBar(): Modifier = if (LocalWindowLayout.current.turnsInHead) navigationBarsPadding() else this

private enum class StepPart { Title, Words, Timers, Dial, Ingredients, Next }

/**
 * The step, and below it what it takes and what comes next. Its letters are as large as all of that leaves room for, so that
 * nobody has to scroll with wet hands.
 */
@Composable
internal fun StepPage(
    index: Int,
    state: CookUiState,
    actions: CookActions,
    box: Map<Int, IngredientRow>,
    clocks: Clocks,
) {
    val shown = state.steps[index]
    val waits = rememberWaits(shown, index)
    val text =
        rememberStepText(
            shown,
            state.checkedIngredients,
            actions.onToggleIngredient,
            amounts = SpanStyle(AromaTheme.colors.accent, fontWeight = FontWeight.Bold, fontFeatureSettings = TABULAR),
        )
    val sizes = AromaTheme.type.let { if (LocalWindowLayout.current.largeSteps) it.cookStepsLarge else it.cookSteps }
    val measurer = rememberTextMeasurer()
    val pageHeight by remember(clocks, index) { derivedStateOf { clocks.pageHeight(index) } }
    val scroll = rememberScrollState()
    SubcomposeLayout(
        Modifier
            .fillMaxSize()
            .softEdges(StepPadding, scroll)
            .verticalScroll(scroll)
            .aboveSystemBar()
            .padding(vertical = StepPadding),
    ) { constraints ->
        fun measured(part: StepPart, content: @Composable () -> Unit) =
            subcompose(part) { Column { content() } }.single().measure(constraints.copy(minHeight = 0))

        val title = measured(StepPart.Title) { StepTitle(shown) }
        val list =
            measured(StepPart.Ingredients) {
                if (box.isNotEmpty()) StepIngredients(state, actions, box, Modifier.padding(top = Space.s24))
            }
        val next = measured(StepPart.Next) { if (state.showNextStep) state.steps.getOrNull(index + 1)?.let { NextStep(it) } }

        // A clock has its room before it is started, so the letters stay as they are.
        val page = pageHeight?.let { (it - StepPadding * 2).roundToPx() } ?: constraints.minHeight
        val free = page - title.height - list.height - next.height
        val button = (Space.s24 + TallButtonHeight).roundToPx()
        val besideFace = free - button - DialToButtons.roundToPx()
        val least = measurer.heightOf(text.text, sizes.last(), constraints.maxWidth - (PageMargin * 2).roundToPx())
        val hasDial = clocks.dials && waits.isNotEmpty() && least <= besideFace - SmallestDial.roundToPx()
        val left =
            when {
                waits.isEmpty() -> free

                hasDial -> besideFace - SmallestDial.roundToPx()

                // The row of a clock takes the place of its button.
                clocks.besidePages || waits.size == 1 -> free - button

                else -> free - button - clocks.oneRow.roundToPx()
            }
        val share = page * if (box.isEmpty()) WHOLE_SHARE else SHARE
        val words =
            measured(StepPart.Words) {
                BoxWithConstraints(Modifier.padding(horizontal = PageMargin)) {
                    NamingText(
                        text,
                        state.checkedIngredients,
                        fittedStyle(text.text, maxWidth, left.toDp(), sizes, otherwise = share.toDp()),
                    )
                }
            }
        val face = minOf(dialIn(constraints.maxWidth.toDp(), page.toDp()), (besideFace - words.height).toDp())
        val timers =
            measured(StepPart.Timers) {
                SideEffect { clocks.roomForDial(index, hasDial) }
                StepTimers(waits, index, state, actions, clocks)
            }
        val dial = measured(StepPart.Dial) { if (hasDial) TimerDials(clocks.of(index).take(1), actions, face, DialAir) }

        val column = listOf(title, words, timers, list)
        val height = maxOf(constraints.minHeight, column.sumOf { it.height } + dial.height + next.height)
        // The dial stands in the middle of the room that the words leave.
        val spare = height - column.sumOf { it.height } - dial.height - next.height
        layout(constraints.maxWidth, height) {
            var y = 0
            column.forEach { part ->
                if (part == list) {
                    val above = if (list.height == 0) spare / 2 else 0
                    dial.placeRelative(0, y + above)
                    y += dial.height
                }
                part.placeRelative(0, y)
                y += part.height
            }
            next.placeRelative(0, height - next.height)
        }
    }
}

private val DialAir = PaddingValues(top = Space.s24)

/** Between what scrolls in cook mode and what stays above and below it. */
internal val StepPadding = Space.s24

/** How much of the page the step may take where it does not fit in with the rest. */
private const val SHARE = 0.45f
private const val WHOLE_SHARE = 0.64f

@Composable
private fun StepTitle(shown: ShownStep) {
    val title = shown.step.title
    if (title.isNullOrBlank()) return
    Text(title, AromaTheme.type.eyebrow, Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s8))
}

internal fun dialIn(width: Dp, height: Dp): Dp = minOf(LargestDial, width - PageMargin * 2, height * DIAL_SHARE).coerceAtLeast(SmallestDial)

private val LargestDial = 260.dp
private val SmallestDial = 160.dp
private const val DIAL_SHARE = 0.44f

private data class Wait(val seconds: Int, val name: String)

/** The times a step names, each with what it is for. */
@Composable
private fun rememberWaits(shown: ShownStep, index: Int): List<Wait> {
    val name = shown.step.title?.takeIf { it.isNotBlank() } ?: stringResource(R.string.cook_step, index + 1)
    return remember(shown, name) {
        val named = shown.durations.map { Wait(it.seconds, shown.foodFor(it) ?: name) }
        val own =
            shown.step.durationSeconds
                ?.takeIf { time -> time > 0 && named.none { it.seconds == time } }
                ?.let { Wait(it, name) }
        (named + listOfNotNull(own)).distinct()
    }
}

/** A button for each time the step names. Once it is started, its clock takes the place of the button. */
@Composable
private fun StepTimers(
    waits: List<Wait>,
    index: Int,
    state: CookUiState,
    actions: CookActions,
    clocks: Clocks,
) {
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val started by remember(clocks, index) { derivedStateOf { clocks.of(index) } }
    // Two foods can take the same time. One button does for both, one after the other.
    val open = waits.filter { wait -> started.none { it.asked == wait.seconds && it.label == wait.name } }.distinctBy { it.seconds }
    AnimatedVisibility(visible = open.isNotEmpty(), enter = RoomOpens, exit = RoomCloses) {
        FlowRow(
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24),
            horizontalArrangement = Arrangement.spacedBy(Space.s8),
            verticalArrangement = Arrangement.spacedBy(Space.s8),
        ) {
            open.forEach { wait ->
                SecondaryButton(
                    text = stringResource(R.string.cook_start_timer, resources.formatDuration(wait.seconds)),
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        actions.onStartTimer(index, wait.seconds, wait.name)
                    },
                    tall = true,
                    icon = R.drawable.ic_timer,
                )
            }
        }
    }
    if (!clocks.besidePages) AlarmHintNote(state.alarmHint.takeIf { started.any { it.isRunning } }, actions.onAllowAlarms)
}

/** What the step needs, to tick off as it goes in. */
@Composable
internal fun StepIngredients(state: CookUiState, actions: CookActions, box: Map<Int, IngredientRow>, modifier: Modifier = Modifier) {
    val all = state.ingredientsInSteps == IngredientsInSteps.All
    val places = box.keys.toList()
    val ticked = places.indices.filterTo(mutableSetOf()) { places[it] in state.checkedIngredients }
    Column(modifier) {
        AsideHead(stringResource(if (all) R.string.cook_all_ingredients else R.string.cook_for_this_step))
        IngredientChecks(
            rows = box.values.toList(),
            checked = ticked,
            onToggle = { actions.onToggleIngredient(places[it]) },
        )
    }
}

/** Above what stands beside the words of a step. */
@Composable
internal fun AsideHead(text: String, modifier: Modifier = Modifier) =
    Text(
        text = text,
        style = AromaTheme.type.label.copy(fontWeight = FontWeight.SemiBold),
        color = AromaTheme.colors.inkSecondary,
        modifier = modifier.padding(horizontal = PageMargin).padding(bottom = Space.s4).semantics { heading() },
    )

/** So that the hands can get ready for it. */
@Composable
private fun NextStep(next: ShownStep) {
    Column(Modifier.padding(top = Space.s32)) {
        AsideHead(stringResource(R.string.cook_next_step))
        Text(
            text = listOfNotNull(next.step.title?.takeIf { it.isNotBlank() }, next.text.text).joinToString(": "),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            maxLines = 2,
            modifier = Modifier.padding(horizontal = PageMargin),
        )
    }
}
