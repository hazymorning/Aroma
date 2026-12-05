package app.aroma.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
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
import app.aroma.core.format.DetectedDuration
import app.aroma.core.format.DurationDetector
import app.aroma.core.format.Markdown
import app.aroma.core.format.StepAmount
import app.aroma.core.format.StepMention
import app.aroma.core.format.StyledText
import app.aroma.ui.theme.AromaTheme

/**
 * Markdown text where durations such as "10 Minuten" become tappable timer links.
 * [onDuration] is null where timers make no sense, e.g. in descriptions.
 */
@Composable
fun rememberRichText(
    markdown: String,
    onDuration: ((DetectedDuration) -> Unit)? = null,
    linkColor: Color = AromaTheme.colors.accent,
): AnnotatedString = rememberStepText(remember(markdown) { Markdown.parse(markdown) }, emptyList(), onDuration, linkColor)

/**
 * Inserts [amounts] styled like the ingredient list and turns durations into timer links.
 * With [onIngredient], tapping a word in [mentions] ticks its ingredient off; [checked] ones fade.
 */
@Composable
fun rememberStepText(
    text: StyledText,
    amounts: List<StepAmount>,
    onDuration: ((DetectedDuration) -> Unit)? = null,
    linkColor: Color = AromaTheme.colors.accent,
    mentions: List<StepMention> = emptyList(),
    checked: Set<Int> = emptySet(),
    onIngredient: ((Int) -> Unit)? = null,
): AnnotatedString {
    val colors = AromaTheme.colors
    val haptics = LocalHapticFeedback.current
    val linkStyles =
        TextLinkStyles(
            style = SpanStyle(color = linkColor, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline),
        )
    val amountStyle = SpanStyle(color = colors.accent, fontWeight = FontWeight.Medium)
    val ingredients =
        remember(mentions, checked, onIngredient, colors, haptics) {
            onIngredient?.let { toggle ->
                val pressed = SpanStyle(background = colors.ink.copy(alpha = PRESSED_TINT))
                IngredientTaps(
                    mentions = mentions,
                    checked = checked,
                    open = TextLinkStyles(pressedStyle = pressed),
                    done = TextLinkStyles(style = SpanStyle(color = colors.inkTertiary), pressedStyle = pressed),
                    onToggle = { ingredient ->
                        val feel = if (ingredient in checked) HapticFeedbackType.ToggleOff else HapticFeedbackType.ToggleOn
                        haptics.performHapticFeedback(feel)
                        toggle(ingredient)
                    },
                )
            }
        }
    return remember(text, amounts, onDuration, linkStyles, amountStyle, ingredients) {
        richText(text, amounts, onDuration, linkStyles, amountStyle, ingredients)
    }
}

private class IngredientTaps(
    val mentions: List<StepMention>,
    val checked: Set<Int>,
    val open: TextLinkStyles,
    val done: TextLinkStyles,
    val onToggle: (Int) -> Unit,
)

/** Matches the ink alpha of [PressTint]. */
private const val PRESSED_TINT = 0.06f

private fun richText(
    styled: StyledText,
    amounts: List<StepAmount>,
    onDuration: ((DetectedDuration) -> Unit)?,
    linkStyles: TextLinkStyles,
    amountStyle: SpanStyle,
    ingredients: IngredientTaps?,
): AnnotatedString {
    val links = styled.spans.filterIsInstance<StyledText.Span.Link>()
    // Never insert amounts inside link text.
    val edits = amounts.filter { amount -> links.none { amount.start > it.start && amount.start < it.end } }.sortedBy { it.start }
    return buildAnnotatedString {
        // Per edit: where its inserted text starts and ends in the new text.
        val moves = mutableListOf<Triple<StepAmount, Int, Int>>()
        var position = 0
        edits.forEach { edit ->
            append(styled.text.substring(position, edit.start))
            val start = length
            append(edit.before)
            withStyle(amountStyle) { append(styledMeasure(edit.line)) }
            append(edit.then)
            moves += Triple(edit, start, length)
            position = edit.end
        }
        append(styled.text.substring(position))

        // Maps an original offset into the new text. A style starting at an inserted amount
        // starts after it, and one ending there ends before it.
        fun moved(offset: Int, end: Boolean): Int {
            var moved = offset
            for ((edit, start, after) in moves) {
                if (offset < edit.start) break
                if (offset == edit.start && (end || edit.end > edit.start)) return start
                if (offset < edit.end) return start
                moved = offset - edit.end + after
            }
            return moved
        }
        styled.spans.forEach { span ->
            val start = moved(span.start, end = false)
            val end = moved(span.end, end = true)
            when (span) {
                is StyledText.Span.Bold -> addStyle(SpanStyle(fontWeight = FontWeight.Medium), start, end)
                is StyledText.Span.Italic -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                is StyledText.Span.Link -> addLink(LinkAnnotation.Url(span.url, linkStyles), start, end)
            }
        }
        val linked = links.map { moved(it.start, end = false) until moved(it.end, end = true) }
        val timed = mutableListOf<IntRange>()
        if (onDuration != null) {
            val taken = linked + moves.map { (_, start, after) -> start until after }
            DurationDetector
                .detect(toAnnotatedString().text)
                .filter { duration -> taken.none { duration.start <= it.last && it.first < duration.end } }
                .forEach { duration ->
                    timed += duration.start until duration.end
                    addLink(
                        LinkAnnotation.Clickable(tag = TIMER_TAG, styles = linkStyles) { onDuration(duration) },
                        duration.start,
                        duration.end,
                    )
                }
        }
        ingredients?.mentions?.forEach { mention ->
            val end = moved(mention.end, end = true)
            // An amount inserted right before the word joins the tap target, e.g. "75 g Couscous".
            val start =
                moves
                    .firstOrNull { (edit, _, after) -> edit.ingredient == mention.ingredient && after == moved(mention.start, end = false) }
                    ?.second ?: moved(mention.start, end = false)
            if (end > start && (linked + timed).none { start <= it.last && it.first < end }) {
                val styles = if (mention.ingredient in ingredients.checked) ingredients.done else ingredients.open
                addLink(
                    LinkAnnotation.Clickable(tag = INGREDIENT_TAG, styles = styles) { ingredients.onToggle(mention.ingredient) },
                    start,
                    end,
                )
            }
        }
    }
}

const val TIMER_TAG = "timer"
const val INGREDIENT_TAG = "ingredient"
