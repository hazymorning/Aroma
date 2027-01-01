package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.Recipe
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

data class IngredientRow(val section: String?, val line: IngredientLine)

@Composable
fun rememberIngredientRows(recipe: Recipe?, scale: Double, measures: MeasureSystem): List<IngredientRow> {
    val locale = currentLocale()
    val ingredients = recipe?.ingredients.orEmpty()
    return remember(ingredients, scale, measures, locale) {
        ingredients.map { IngredientRow(it.section, IngredientFormatter.format(it, scale, locale, measures)) }
    }
}

/** The amounts in one column, what they belong to in the next. */
@Composable
fun IngredientList(rows: List<IngredientRow>, checked: Set<Int>, onToggle: (Int) -> Unit, modifier: Modifier = Modifier) {
    val amounts = remember(rows) { rows.map { it.line.measure } }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val column = amountColumn(amounts, maxWidth)
        Column {
            rows.forEachIndexed { index, row ->
                val section = row.section?.takeIf { it.isNotBlank() }
                if (section != null) ListPart(section, first = index == 0)
                if (index > 0 && section == null) Separator()
                IngredientLineRow(
                    amount = amounts[index],
                    line = row.line,
                    column = column,
                    checked = index in checked,
                    onToggle = { onToggle(index) },
                )
            }
        }
    }
}

/** With [fits] every amount has room for itself in one line. */
@Immutable
internal class AmountColumn(val width: Dp, val fits: Boolean)

/** As wide as the widest of the [amounts], but never more than a part of the [room]. */
@Composable
internal fun amountColumn(amounts: List<String>, room: Dp): AmountColumn {
    val style = AromaTheme.type.amount
    val textMeasurer = rememberTextMeasurer()
    val widest = remember(amounts, style) { amounts.maxOfOrNull { textMeasurer.measure(it, style).size.width } ?: 0 }
    val wanted = with(LocalDensity.current) { widest.toDp() }
    val width = wanted.coerceIn(LeastAmounts, maxOf(LeastAmounts, (room - PageMargin * 2) * AMOUNT_SHARE))
    return AmountColumn(width, fits = wanted <= width)
}

private val LeastAmounts = 78.dp
internal val AmountGap = Space.s16
private const val AMOUNT_SHARE = 0.4f

/** Such as "For the sauce". */
@Composable
internal fun ListPart(name: String, modifier: Modifier = Modifier, first: Boolean = false) =
    GroupHead(name, modifier.padding(start = PageMargin, end = PageMargin, top = if (first) Space.s4 else Space.s24, bottom = Space.s4))

@Composable
private fun IngredientLineRow(
    amount: String,
    line: IngredientLine,
    column: AmountColumn,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colors = AromaTheme.colors
    val amountColor by animateColorAsState(if (checked) colors.inkTertiary else colors.accent, Motion.state(), label = "amount")
    val strike by animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "ingredientStrike")
    Row(
        modifier = Modifier.fillMaxWidth().checks(checked, onToggle = onToggle).padding(horizontal = PageMargin, vertical = LinePadding),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.width(column.width)) {
            if (column.fits) {
                RollingText(amount, AromaTheme.type.amount, color = amountColor)
            } else {
                Text(amount, AromaTheme.type.amount, color = amountColor)
            }
        }
        Spacer(Modifier.width(AmountGap))
        Box(Modifier.weight(1f)) { IngredientName(line, checked, strike = { strike }) }
    }
}

internal val LinePadding = 14.dp

@Composable
private fun IngredientName(line: IngredientLine, checked: Boolean, strike: () -> Float) {
    val colors = AromaTheme.colors
    val ink by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "ingredient")
    StruckText(line.styledText(if (checked) ink else colors.inkSecondary), AromaTheme.type.body, ink, strike)
}

/** Ingredients to tick off while cooking, set like a shopping list. */
@Composable
internal fun IngredientChecks(rows: List<IngredientRow>, checked: Set<Int>, onToggle: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        rows.forEachIndexed { index, row ->
            val section = row.section?.takeIf { it.isNotBlank() }
            if (section != null) ListPart(section, first = index == 0)
            if (index > 0 && section == null) Separator(start = ItemSize.Regular.words)
            IngredientCheck(row.line, index in checked, onToggle = { onToggle(index) })
        }
    }
}

@Composable
private fun IngredientCheck(line: IngredientLine, checked: Boolean, onToggle: () -> Unit) {
    val colors = AromaTheme.colors
    val amount by animateColorAsState(if (checked) colors.inkTertiary else colors.accent, Motion.state(), label = "amount")
    val ink by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "ingredient")
    val strike by animateFloatAsState(if (checked) 1f else 0f, Motion.state(), label = "ingredientStrike")
    CheckedRow(checked, ItemSize.Regular, Modifier.checks(checked, onToggle = onToggle)) {
        NameAndAmount(line, ink, amount, Modifier.weight(1f), done = checked, strike = { strike })
    }
}
