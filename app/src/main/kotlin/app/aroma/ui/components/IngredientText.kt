package app.aroma.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.aroma.core.format.IngredientLine
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.ui.theme.TABULAR

val IngredientLine.measure: String get() = measureText(NARROW_NO_BREAK_SPACE)

fun IngredientLine.styled(amountColor: Color, noteColor: Color = Color.Unspecified): AnnotatedString =
    buildAnnotatedString {
        withStyle(SpanStyle(color = amountColor, fontFeatureSettings = TABULAR)) { append(measure) }
        if (hasMeasure && text.isNotBlank()) append(' ')
        append(styledText(noteColor))
    }

fun IngredientLine.styledText(noteColor: Color): AnnotatedString =
    buildAnnotatedString {
        append(text)
        note?.let {
            append(", ")
            withStyle(SpanStyle(color = noteColor)) { append(it) }
        }
    }
