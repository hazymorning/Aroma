package app.aroma.feature.cook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.ShownStep
import app.aroma.data.formatDuration
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.ui.components.BoxHeader
import app.aroma.ui.components.INGREDIENT_TAG
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.breakable
import app.aroma.ui.components.inViewAboveBar
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.WindowLayout
import app.aroma.ui.theme.WindowWidth

/** Tablets stand further away than a phone in the hand, so the steps are larger there. */
internal val WindowLayout.largeSteps: Boolean get() = width >= WindowWidth.Medium && !shortHeight

@Composable
internal fun StepPage(
    index: Int,
    state: CookUiState,
    actions: CookActions,
    box: Map<Int, IngredientRow>,
    barRoom: Dp,
) {
    val window = LocalWindowLayout.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val shown = state.steps[index]
    val step = shown.step
    val count = state.steps.size
    val label = stringResource(R.string.cook_step_of, index + 1, count)
    val lengths =
        remember(shown) { (shown.durations.map { it.seconds } + listOfNotNull(step.durationSeconds?.takeIf { it > 0 })).distinct() }
    val startTimer = { seconds: Int ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.onStartTimer(seconds, label)
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .inViewAboveBar(barRoom)
            .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = barRoom + EndSpace),
    ) {
        if (!window.shortHeight) {
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = label }) {
                Text((index + 1).toString(), style = AromaTheme.type.numeralLarge, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(Space.s8))
                Text(stringResource(R.string.cook_of_count, count), style = AromaTheme.type.meta, modifier = Modifier.alignByBaseline())
            }
            Spacer(Modifier.height(Space.s16))
        }
        if (!step.title.isNullOrBlank()) {
            Text(step.title, style = AromaTheme.type.label, modifier = Modifier.padding(bottom = EyebrowGap))
        }
        StepText(
            rememberStepText(
                shown,
                state.checkedIngredients,
                actions.onToggleIngredient,
                links = TextLinkStyles(SpanStyle(color = AromaTheme.colors.accent)),
                onTimer = startTimer,
            ),
            style = if (window.largeSteps) AromaTheme.type.cookStepLarge else AromaTheme.type.cookStep,
        )
        if (lengths.isNotEmpty()) {
            FlowRow(modifier = Modifier.padding(top = Space.s16), horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
                lengths.forEach { seconds ->
                    SecondaryButton(
                        text = stringResource(R.string.cook_start_timer, resources.formatDuration(seconds)),
                        onClick = { startTimer(seconds) },
                        icon = R.drawable.ic_timer,
                        compact = true,
                    )
                }
            }
        }
        if (box.isNotEmpty()) StepIngredients(state, actions, box, Modifier.padding(top = Space.s24))
        if (state.showNextStep) state.steps.getOrNull(index + 1)?.let { NextStep(it, Modifier.padding(top = Space.s24)) }
    }
}

/** What the step needs, to tick off as it goes in. */
@Composable
internal fun StepIngredients(state: CookUiState, actions: CookActions, box: Map<Int, IngredientRow>, modifier: Modifier = Modifier) {
    val all = state.ingredientsInSteps == IngredientsInSteps.All
    val places = box.keys.toList()
    val ticked = places.indices.filterTo(mutableSetOf()) { places[it] in state.checkedIngredients }
    TonalBox(modifier) {
        BoxHeader(
            title = stringResource(if (all) R.string.cook_all_ingredients else R.string.cook_for_this_step),
            meta = stringResource(R.string.cook_ticked_of, ticked.size, box.size),
        )
        IngredientList(
            rows = box.values.toList(),
            checked = ticked,
            onToggle = { actions.onToggleIngredient(places[it]) },
            checks = true,
            modifier = Modifier.padding(top = Space.s4),
        )
    }
}

@Composable
private fun NextStep(next: ShownStep, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(stringResource(R.string.cook_next_step), style = AromaTheme.type.label, color = AromaTheme.colors.inkSecondary)
        Spacer(Modifier.height(EyebrowGap))
        Text(
            text = listOfNotNull(next.step.title?.takeIf { it.isNotBlank() }, next.text.text).joinToString(". "),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            maxLines = 2,
        )
    }
}

@Composable
private fun StepText(text: AnnotatedString, style: TextStyle) {
    val underline = AromaTheme.colors.accent.copy(alpha = 0.5f)
    val breakable = remember(text) { text.breakable() }
    val links =
        remember(breakable) {
            breakable.getLinkAnnotations(0, breakable.length).filterNot { (it.item as? LinkAnnotation.Clickable)?.tag == INGREDIENT_TAG }
        }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = breakable,
        style = style,
        onTextLayout = { layout = it },
        modifier = Modifier.drawBehind { layout?.let { drawUnderlines(it, links, underline) } },
    )
}

private fun DrawScope.drawUnderlines(layout: TextLayoutResult, links: List<AnnotatedString.Range<LinkAnnotation>>, color: Color) {
    val below = Space.s4.toPx()
    val stroke = 1.dp.toPx()
    links.forEach { link ->
        for (line in layout.getLineForOffset(link.start)..layout.getLineForOffset(link.end - 1)) {
            val start = maxOf(link.start, layout.getLineStart(line))
            val end = minOf(link.end, layout.getLineEnd(line, visibleEnd = true))
            if (end <= start) continue
            val y = layout.getLineBaseline(line) + below
            drawLine(color, Offset(layout.getBoundingBox(start).left, y), Offset(layout.getBoundingBox(end - 1).right, y), stroke)
        }
    }
}
