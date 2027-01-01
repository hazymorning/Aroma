package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import app.aroma.core.format.IngredientLine
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

fun IngredientLine.styledText(noteColor: Color): AnnotatedString =
    buildAnnotatedString {
        append(name)
        note?.let {
            append(", ")
            withStyle(SpanStyle(color = noteColor)) { append(it) }
        }
    }

/**
 * What stands beside a circle: the names on one edge, so the eye can run down them, and at the end of the row the [mark] and
 * the amount. A name that would get less than half of the row or have a word split has its amount below it.
 */
@Composable
internal fun NameAndAmount(
    line: IngredientLine,
    ink: Color,
    amountInk: Color,
    modifier: Modifier = Modifier,
    style: TextStyle = AromaTheme.type.item,
    done: Boolean = false,
    strike: () -> Float = { 0f },
    mark: @Composable () -> Unit = {},
) {
    val soft = if (done) ink else AromaTheme.colors.inkSecondary
    val locale = currentLocale()
    val named = line.text.isNotBlank()
    val name = remember(line, soft, locale) { if (named) line.nameFirst(locale).styledText(soft) else AnnotatedString(line.measure) }
    val measured = named && line.hasMeasure
    Layout(
        contents =
            listOf(
                { StruckText(name, style, ink, strike) },
                { if (measured) Text(line.measure, style.copy(fontWeight = FontWeight.SemiBold), color = amountInk) },
                mark,
            ),
        modifier = modifier,
    ) { (words, figures, marks), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = Space.s12.roundToPx()
        val sign = marks.firstOrNull()?.measure(loose)
        val signRoom = if (sign != null) sign.width + gap else 0
        val amount = figures.firstOrNull()?.measure(loose.copy(maxWidth = (width - signRoom).coerceAtLeast(0)))
        val room = width - signRoom - if (amount != null) amount.width + gap else 0
        val text = words.first()
        val height = constraints.maxHeight
        val fits = text.maxIntrinsicWidth(height) <= room
        val beside = amount == null || fits || (room >= width / 2 && text.minIntrinsicWidth(height) <= room)
        val laid = text.measure(loose.copy(maxWidth = if (beside) room else width - signRoom))
        val end = width - (amount?.width ?: 0)
        if (beside) {
            val lower = maxOf(laid[FirstBaseline], amount?.get(FirstBaseline) ?: 0)
            val textTop = lower - laid[FirstBaseline]
            val amountTop = lower - (amount?.get(FirstBaseline) ?: 0)
            val whole = maxOf(textTop + laid.height, amountTop + (amount?.height ?: 0))
            layout(width, whole) {
                laid.placeRelative(0, textTop)
                amount?.placeRelative(end, amountTop)
                sign?.placeRelative(end - (if (amount != null) gap else 0) - sign.width, (whole - sign.height) / 2)
            }
        } else {
            layout(width, laid.height + amount.height) {
                laid.placeRelative(0, 0)
                amount.placeRelative(0, laid.height)
                sign?.placeRelative(width - sign.width, (laid.height + amount.height - sign.height) / 2)
            }
        }
    }
}
