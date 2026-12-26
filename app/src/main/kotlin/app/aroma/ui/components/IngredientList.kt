package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.Recipe
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import app.aroma.ui.theme.tabular

data class IngredientRow(val section: String?, val line: IngredientLine)

@Composable
fun rememberIngredientRows(recipe: Recipe?, scale: Double, measures: MeasureSystem): List<IngredientRow> {
    val locale = currentLocale()
    val ingredients = recipe?.ingredients.orEmpty()
    return remember(ingredients, scale, measures, locale) {
        ingredients.map { IngredientRow(it.section, IngredientFormatter.format(it, scale, locale, measures)) }
    }
}

@Composable
fun IngredientList(
    rows: List<IngredientRow>,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
    checks: Boolean = false,
) {
    val amountStyle = AromaTheme.type.body.tabular()
    val textMeasurer = rememberTextMeasurer()
    val amounts = remember(rows) { rows.map { it.line.measure } }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val widest = remember(amounts, amountStyle) { amounts.maxOfOrNull { textMeasurer.measure(it, amountStyle).size.width } ?: 0 }
        val anyAmount = amounts.any { it.isNotEmpty() }
        val widestAmount = with(density) { widest.toDp() }
        val column = if (anyAmount) widestAmount.coerceAtLeast(AmountColumn).coerceAtMost(maxWidth * AMOUNT_SHARE) else 0.dp
        val rolls = widestAmount <= column
        Column {
            rows.forEachIndexed { index, row ->
                if (!row.section.isNullOrBlank()) {
                    Text(
                        text = row.section,
                        style = AromaTheme.type.groupLabel,
                        modifier = Modifier.padding(top = if (index == 0) Space.s12 else Space.s24).semantics { heading() },
                    )
                }
                IngredientLineRow(
                    amount = amounts[index],
                    line = row.line,
                    amountWidth = column,
                    rolls = rolls,
                    checked = index in checked,
                    onToggle = { onToggle(index) },
                    checks = checks,
                )
            }
        }
    }
}

private val AmountColumn = 56.dp
private const val AMOUNT_SHARE = 0.42f

@Composable
private fun IngredientLineRow(
    amount: String,
    line: IngredientLine,
    amountWidth: Dp,
    rolls: Boolean,
    checked: Boolean,
    onToggle: () -> Unit,
    checks: Boolean,
) {
    val colors = AromaTheme.colors
    val amountColor by animateColorAsState(if (checked) colors.inkTertiary else colors.accent, Motion.state(), label = "amount")
    val textColor by animateColorAsState(if (checked) colors.inkTertiary else colors.ink, Motion.state(), label = "ingredient")
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (checks) TouchTarget else IngredientRowHeight)
                .checks(checked, onToggle = onToggle)
                .padding(vertical = Space.s8),
        verticalAlignment = if (checks) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (checks) {
            CheckCircle(checked)
            Spacer(Modifier.width(Space.s12))
        }
        if (amountWidth > 0.dp) {
            if (rolls) {
                Box(Modifier.width(amountWidth), contentAlignment = Alignment.TopEnd) {
                    RollingText(amount, style = AromaTheme.type.body.tabular(), color = amountColor)
                }
            } else {
                Text(
                    text = amount,
                    style = AromaTheme.type.body.tabular(),
                    color = amountColor,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(amountWidth),
                )
            }
            Spacer(Modifier.width(Space.s16))
        }
        Text(
            text = line.styledText(if (checked) colors.inkTertiary else colors.inkSecondary),
            style = AromaTheme.type.body,
            color = textColor,
            modifier = Modifier.weight(1f),
        )
    }
}

val IngredientRowHeight: Dp = 40.dp
