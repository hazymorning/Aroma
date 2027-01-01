package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import app.aroma.core.format.Markdown
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.core.format.ShownStep
import app.aroma.core.format.StepAmount
import app.aroma.core.format.StyledText
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PRESS
import app.aroma.ui.theme.TABULAR

@Composable
fun rememberRichText(markdown: String): AnnotatedString {
    val links = underlinedLinks()
    return remember(markdown, links) {
        val text = Markdown.parse(markdown)
        buildAnnotatedString {
            append(text.text)
            text.spans.forEach { addSpan(it, it.start, it.end, links) }
        }
    }
}

/** The step for a NamingText, with its amounts written in and set in [amounts]. A tap on an ingredient ticks it off. */
@Composable
fun rememberStepText(
    step: ShownStep,
    checked: Set<Int>,
    onIngredient: (Int) -> Unit,
    amounts: SpanStyle = SpanStyle(AromaTheme.colors.accent, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TABULAR),
): AnnotatedString {
    val links = underlinedLinks()
    val colors = AromaTheme.colors
    val haptics = LocalHapticFeedback.current
    return remember(step, checked, onIngredient, links, amounts, colors, haptics) {
        val pressed = SpanStyle(background = colors.ink.copy(alpha = PRESS))
        stepText(step, amounts, links) { ingredient ->
            val ticked = ingredient in checked
            val style = if (ticked) SpanStyle(color = colors.inkSecondary) else null
            LinkAnnotation.Clickable("ingredient", TextLinkStyles(style, pressedStyle = pressed)) {
                haptics.performHapticFeedback(if (ticked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn)
                onIngredient(ingredient)
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun underlinedLinks() =
    TextLinkStyles(SpanStyle(AromaTheme.colors.accent, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))

private fun AnnotatedString.Builder.addSpan(span: StyledText.Span, start: Int, end: Int, links: TextLinkStyles) =
    when (span) {
        is StyledText.Span.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, end)
        is StyledText.Span.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
        is StyledText.Span.Link -> addLink(LinkAnnotation.Url(span.url, links), start, end)
    }

/** The space in "2 Zwiebeln". */
private val NumberAndWord = Regex("""(?<=[\d½¼¾⅓⅔⅛]) (?=\p{L})""")
private const val HARD_SPACE = "$NO_BREAK_SPACE"

private data class Written(val amount: StepAmount, val start: Int, val end: Int)

private fun stepText(
    step: ShownStep,
    amountStyle: SpanStyle,
    links: TextLinkStyles,
    ingredient: (Int) -> LinkAnnotation.Clickable,
): AnnotatedString =
    buildAnnotatedString {
        val text = step.text.text.replace(NumberAndWord, HARD_SPACE)
        val urls = step.text.spans.filterIsInstance<StyledText.Span.Link>()
        // A link keeps its words, so no amount goes into it.
        val amounts = step.amounts.filter { amount -> urls.none { amount.start > it.start && amount.start < it.end } }
        val written = mutableListOf<Written>()
        var position = 0
        amounts.sortedBy { it.start }.forEach { amount ->
            append(text.substring(position, amount.start))
            val start = length
            append(amount.before)
            val measure = amount.line.measure
            withStyle(amountStyle) { append(measure) }
            append(if (measure.lastOrNull()?.isLetter() == false) amount.then.replaceFirst(" ", HARD_SPACE) else amount.then)
            written += Written(amount, start, length)
            position = amount.end
        }
        append(text.substring(position))

        fun moved(offset: Int, end: Boolean = false): Int {
            var moved = offset
            for ((amount, start, after) in written) {
                if (offset < amount.start) break
                if (offset < amount.end || (end && offset == amount.start)) return start
                moved = offset - amount.end + after
            }
            return moved
        }
        step.text.spans.forEach { addSpan(it, moved(it.start), moved(it.end, end = true), links) }

        val taken = urls.mapTo(mutableListOf()) { moved(it.start) until moved(it.end, end = true) }

        fun addTap(start: Int, end: Int, named: Int) {
            if (start >= end || taken.any { start <= it.last && it.first < end }) return
            taken += start until end
            addLink(ingredient(named), start, end)
            addStringAnnotation(NAMED, named.toString(), start, end)
        }
        step.mentions.forEach { mention ->
            val word = moved(mention.start)
            // The amount in front of a word belongs to it, as in "75 g Couscous", so a tap on either ticks the ingredient off.
            val before = written.firstOrNull { it.amount.ingredient == mention.ingredient && it.end == word }
            addTap(before?.start ?: word, moved(mention.end, end = true), mention.ingredient)
        }
    }
