package app.aroma.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.aroma.core.format.DisplayQuantity
import app.aroma.core.format.IngredientLine
import app.aroma.ui.theme.TABULAR

private val TabularStyle = SpanStyle(fontFeatureSettings = TABULAR)

/** Joins a number to its unit, e.g. "500 g". */
const val NARROW_NO_BREAK_SPACE = "\u202F"

/** Tabular figures with Unicode fractions, which the app's fonts include, e.g. "2 ½". */
fun AnnotatedString.Builder.appendQuantity(quantity: DisplayQuantity) {
    withStyle(TabularStyle) { append(quantity.toPlainText().replace(" ", NARROW_NO_BREAK_SPACE)) }
}

/** Amount and unit of [line], e.g. "250 g" or "1–2 EL". */
fun styledMeasure(line: IngredientLine): AnnotatedString =
    buildAnnotatedString {
        line.amount?.let { appendQuantity(it) }
        line.upTo?.let {
            append('–')
            appendQuantity(it)
        }
        if (!line.unit.isNullOrBlank()) {
            if (line.amount != null) append(NARROW_NO_BREAK_SPACE)
            append(line.unit)
        }
    }
