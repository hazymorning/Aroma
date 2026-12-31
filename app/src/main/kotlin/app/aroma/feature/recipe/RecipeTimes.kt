package app.aroma.feature.recipe

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.minutes
import app.aroma.core.format.totalTime
import app.aroma.core.model.Recipe
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Space
import kotlinx.coroutines.flow.filterNotNull
import kotlin.time.Duration.Companion.minutes

/** One of the times of a recipe. In the bar it is as long as its [minutes]. */
private class TimePart(
    val value: String,
    val label: String,
    val minutes: Int?,
    val tone: Tone,
) {
    enum class Tone { Preparing, Cooking, Rest }
}

/**
 * How long it takes, as a bar in which every part has its share. If the dish also has to rest, the last part is that time and
 * names all of it together.
 */
@Composable
internal fun RecipeTimes(recipe: Recipe, modifier: Modifier = Modifier) {
    val parts = timeParts(recipe)
    if (parts.isEmpty()) return
    BoxWithConstraints(modifier) {
        val widths = partWidths(parts, maxWidth)
        if (parts.size > 1 && widths != null) TimeBar(parts, widths) else TimeRows(parts)
    }
}

@Composable
@ReadOnlyComposable
private fun timeParts(recipe: Recipe): List<TimePart> {
    val cooking = stringResource(if (recipe.bakes()) R.string.recipe_bake_time else R.string.recipe_cook_time)
    val parts =
        listOfNotNull(
            recipeTimeText(recipe.prepTime)?.let {
                TimePart(it, stringResource(R.string.recipe_prep_time), recipe.prepTime.minutes(), TimePart.Tone.Preparing)
            },
            recipeTimeText(recipe.cookTime)?.let { TimePart(it, cooking, recipe.cookTime.minutes(), TimePart.Tone.Cooking) },
        )
    val total = totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime)
    val all = recipeTimeText(total) ?: return parts
    val named = parts.map { it.minutes }
    val rest = total.minutes()?.let { it - named.sumOf { part -> part ?: 0 } }
    if (parts.isNotEmpty() && rest != null && rest <= 0) return parts
    return parts + TimePart(all, stringResource(R.string.recipe_total_time), rest, TimePart.Tone.Rest)
}

@Composable
private fun TimeBar(parts: List<TimePart>, widths: List<Dp>) {
    val colors = AromaTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(PartGap)) {
        parts.forEachIndexed { index, part ->
            Column(Modifier.width(widths[index]).semantics(mergeDescendants = true) {}) {
                Text(withLargeFigures(part.value), figureStyle(), maxLines = 1)
                val tone =
                    when (part.tone) {
                        TimePart.Tone.Preparing -> colors.accent.copy(alpha = colors.accent.alpha * PREPARING)
                        TimePart.Tone.Cooking -> colors.accent
                        TimePart.Tone.Rest -> colors.raised
                    }
                Spacer(
                    Modifier
                        .padding(vertical = Space.s8)
                        .fillMaxWidth()
                        .height(BarHeight)
                        .background(tone, CircleShape),
                )
                Text(part.label, AromaTheme.type.meta, maxLines = 1)
            }
        }
    }
}

/** For a single time, and for times that have no room side by side. */
@Composable
private fun TimeRows(parts: List<TimePart>) {
    Column {
        parts.forEachIndexed { index, part ->
            if (index > 0) Separator(start = 0.dp, end = 0.dp)
            Row(
                Modifier.fillMaxWidth().padding(vertical = Space.s8).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
            ) {
                Text(part.label, AromaTheme.type.subtitle, Modifier.weight(1f).alignByBaseline())
                Text(withLargeFigures(part.value), figureStyle(), Modifier.alignByBaseline())
            }
        }
    }
}

/**
 * Every part gets its share of the [room], but never less than its words need. Null if those do not fit side by side. A part
 * without minutes counts as long as the average of the others.
 */
@Composable
private fun partWidths(parts: List<TimePart>, room: Dp): List<Dp>? {
    val type = AromaTheme.type
    val figures = figureStyle()
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val needed =
        parts.map { part ->
            val value = withLargeFigures(part.value)
            val width =
                remember(value, part.label, type, measurer) {
                    maxOf(measurer.measure(value, figures).size.width, measurer.measure(part.label, type.meta).size.width)
                }
            with(density) { width.toDp() } + PartAir
        }
    val free = room - PartGap * (parts.size - 1)
    if (needed.reduce(Dp::plus) > free) return null
    val average =
        parts
            .mapNotNull { it.minutes }
            .ifEmpty { listOf(1) }
            .average()
            .toFloat()
    val shares = parts.map { (it.minutes?.toFloat() ?: average).coerceAtLeast(1f) }
    // Whoever needs more than its share takes it, and the others divide what is left.
    val fixed = arrayOfNulls<Dp>(parts.size)
    while (true) {
        val left = free - fixed.filterNotNull().fold(0.dp, Dp::plus)
        val open = shares.indices.filter { fixed[it] == null }
        val sum = open.sumOf { shares[it].toDouble() }.toFloat()
        val short = open.filter { left * (shares[it] / sum) < needed[it] }
        if (short.isEmpty()) return shares.indices.map { fixed[it] ?: (left * (shares[it] / sum)) }
        short.forEach { fixed[it] = needed[it] }
    }
}

private val PartGap = Space.s4
private val PartAir = Space.s12
private val BarHeight = 6.dp
private const val PREPARING = 0.42f

/** These figures stand in no column, so each is only as wide as it needs to be. */
@Composable
@ReadOnlyComposable
private fun figureStyle() = AromaTheme.type.numeral

/**
 * "1 Std. 10 Min." with the figures large and the words small beside them. The space before a figure is a large one, so that
 * each figure stands closer to its own word. A time in words only stays as it is.
 */
@Composable
@ReadOnlyComposable
private fun withLargeFigures(time: String): AnnotatedString {
    val type = AromaTheme.type
    val figures = Figures.findAll(time).map { it.range }.toList()
    if (figures.isEmpty()) return AnnotatedString(time, type.numeralSmall.toSpanStyle())
    return buildAnnotatedString {
        append(time)
        var end = 0
        (figures + listOf(time.length..time.length)).forEach { figure ->
            val words = time.substring(end, figure.first).trimEnd()
            if (words.isNotEmpty()) addStyle(type.bodySmall.toSpanStyle(), end, end + words.length)
            end = figure.last + 1
        }
    }
}

private val Figures = Regex("""\d+(?:[.,:–]\d+)*""")
