package app.aroma.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import kotlin.math.roundToInt

/** Replaces Material's `Text` with [breakable] line breaks and ellipses after whole words. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    Text(
        text = remember(text) { AnnotatedString(text) },
        modifier = modifier,
        color = color,
        style = style,
        textAlign = textAlign,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
    textAlign: TextAlign? = null,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val prepared = remember(text) { text.breakable() }
    val shortens = overflow == TextOverflow.Ellipsis && maxLines != Int.MAX_VALUE
    // Word-boundary cut and the width it was measured at; set once the text overflows.
    var cut by remember(prepared, maxLines, shortens) { mutableStateOf<Cut?>(null) }
    val shown = cut?.at?.let { prepared.ellipsis(it) } ?: prepared
    androidx.compose.material3.Text(
        text = shown,
        modifier = modifier,
        color = color,
        textAlign = textAlign,
        // Clip until measured, so the cut is found within what fits.
        overflow = if (shortens && cut == null) TextOverflow.Clip else overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = { result ->
            if (shortens) {
                val width = result.layoutInput.constraints.maxWidth
                val current = cut
                cut =
                    when {
                        current == null -> if (result.hasVisualOverflow) Cut(wordEnd(prepared.text, result), width) else null

                        // Re-measure only with more room: a menu sized to its widest row narrows to the cut,
                        // and re-measuring the full text there would widen it again in an endless loop.
                        width > current.width -> null

                        // The "…" does not fit after the last word, so drop one more word.
                        current.at != null && result.hasVisualOverflow -> Cut(previousWordEnd(prepared.text, current.at), width)

                        else -> current
                    }
            }
            onTextLayout?.invoke(result)
        },
        style = style,
    )
}

/**
 * [Text] whose lines run about equally long, as CSS's `text-wrap: balance` sets them: as narrow as it can be
 * without needing another line, so a title never leaves one short word on a line of its own. Android's own
 * balanced breaking leaves the last line out of its sums, so two lines can still end in a single word.
 */
@Composable
fun BalancedText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val widest = constraints.maxWidth
        val balanced = remember(text, style, widest) { balance(measurer, text.breakable(), style, widest) }
        if (balanced == null) {
            Text(text, style = style)
        } else {
            Text(text, style = balanced.style, modifier = Modifier.width(with(LocalDensity.current) { balanced.width.toDp() }))
        }
    }
}

private class Balanced(val style: TextStyle, val width: Int)

/**
 * Centres a figure set in [fontSize] in the space it is given, by its digits rather than its line: digits sit on
 * the baseline, so centring the line box sets them too high.
 */
fun Modifier.figuresCentred(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(width, height) { placeable.place((width - placeable.width) / 2, (height / 2f - middle).roundToInt()) }
    }

/**
 * Moves a figure set in [fontSize] within its own line, so its digits stand in the line's middle: beside it, words
 * and buttons that centre on the line then centre on the digits.
 */
fun Modifier.figuresCentredInLine(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(placeable.width, placeable.height) { placeable.place(0, (placeable.height / 2f - middle).roundToInt()) }
    }

/** Digit height of the serif face as a fraction of the font size. */
private const val FIGURE_HEIGHT = 0.7f

/**
 * The narrowest width at which [text] keeps the lines it takes at [widest]. Hyphens stay off, so words are not
 * split merely because the lines got shorter, and no line gets narrower than the longest word, which Android
 * would break between two letters. Null if it takes one line, or a word is too wide to fit unbroken.
 */
private fun balance(measurer: TextMeasurer, text: String, style: TextStyle, widest: Int): Balanced? {
    if (widest == Constraints.Infinity) return null
    val whole = style.copy(hyphens = Hyphens.None)
    val longestWord = measurer.longestWord(text, whole)
    if (longestWord > widest) return null

    fun lines(width: Int) = measurer.measure(text, whole, constraints = Constraints(maxWidth = width)).lineCount
    val lines = lines(widest)
    if (lines < 2) return null
    var tooNarrow = longestWord - 1
    var fits = widest
    while (fits - tooNarrow > 1) {
        val middle = (tooNarrow + fits) / 2
        if (lines(middle) > lines) tooNarrow = middle else fits = middle
    }
    return Balanced(whole, fits)
}

/** Width of the widest run of [text] that no line may break, set in [style]. */
internal fun TextMeasurer.longestWord(text: String, style: TextStyle): Int =
    text.breakable().split(' ', '\n', ZERO_WIDTH_SPACE).maxOf { measure(it, style, softWrap = false).size.width }

/** [at] is null when the last line is one long word; [width] is what the cut was measured at. */
private data class Cut(val at: Int?, val width: Int)

/** End of the last whole word or word part on the last line, punctuation trimmed; null if none. */
private fun wordEnd(text: String, layout: TextLayoutResult): Int? {
    val line = layout.lineCount - 1
    val start = layout.getLineStart(line)
    val end = layout.getLineEnd(line, visibleEnd = true)
    // The last word is whole only if a break follows it.
    val whole = end < text.length && (text[end].endsWord() || text[end - 1] == ZERO_WIDTH_SPACE)
    return if (whole) trimmed(text, end, start) else previousWordEnd(text, end, start)
}

/** End of the word or part before the one ending at [end], not before [start]; null if none. */
private fun previousWordEnd(text: String, end: Int, start: Int = 0): Int? {
    val space = (end - 1 downTo start + 1).firstOrNull { text[it].endsWord() } ?: return null
    return trimmed(text, space, start)
}

/** Whitespace, or the zero-width space [breakable] puts after a hyphen. */
private fun Char.endsWord() = isWhitespace() || this == ZERO_WIDTH_SPACE

/** Moves [end] back over spaces and punctuation an ellipsis should not follow. */
private fun trimmed(text: String, end: Int, start: Int): Int? {
    var at = end
    while (at > start && (text[at - 1].endsWord() || text[at - 1] in TRAILING)) at--
    return at.takeIf { it > start }
}

/** Dropped before an ellipsis, so "Teig, …" becomes "Teig…". */
private const val TRAILING = ",;:–-·"

/** Truncates at [end] and appends "…" in the style of the last kept character. */
fun AnnotatedString.ellipsis(end: Int): AnnotatedString =
    buildAnnotatedString {
        append(this@ellipsis.subSequence(0, end))
        withStyle(this@ellipsis.spanStyleAt((end - 1).coerceAtLeast(0))) { append(ELLIPSIS) }
    }

private const val ELLIPSIS = '…'

private const val ZERO_WIDTH_SPACE = '\u200B'

/** Inside a word it keeps Android's hyphenator off that word. */
private const val WORD_JOINER = '\u2060'

private const val NON_BREAKING_HYPHEN = '‑'

/** Hyphen between letters, e.g. "Zitronen-Baiser", unless a zero-width space already follows it. */
private val JoiningHyphen = Regex("(?<=\\p{L})[-\u2010\u2011](?=\\p{L})")

/** First letter of a 4 to 7 letter word, too short to hyphenate well, unless already joined. */
private val ShortWord = Regex("(?<![\\p{L}\u2060])\\p{L}(?=\\p{L}{3,6}(?!\\p{L}))")

/**
 * Adds a zero-width space after hyphens, since Android never hyphenates a word that contains one,
 * and a word joiner to keep 4 to 7 letter words from splitting badly ("Sa-lat"). Idempotent.
 */
fun String.breakable(): String = AnnotatedString(this).breakable().text

/** Keeps styles, links and annotations on their original characters. */
fun AnnotatedString.breakable(): AnnotatedString {
    val source = text
    val inserts =
        (
            JoiningHyphen.findAll(source).map { it.range.first to ZERO_WIDTH_SPACE } +
                ShortWord.findAll(source).map { it.range.first to WORD_JOINER }
        ).groupBy({ it.first }, { it.second })
    if (inserts.isEmpty() && NON_BREAKING_HYPHEN !in source) return this
    // Maps each source offset, including the end, to its position in the new text.
    val moved = IntArray(source.length + 1)
    val built = StringBuilder(source.length + inserts.size)
    source.forEachIndexed { index, char ->
        moved[index] = built.length
        built.append(if (char == NON_BREAKING_HYPHEN) '-' else char)
        inserts[index]?.forEach { built.append(it) }
    }
    moved[source.length] = built.length
    val original = this
    return buildAnnotatedString {
        append(built.toString())
        original.spanStyles.forEach { addStyle(it.item, moved[it.start], moved[it.end]) }
        original.paragraphStyles.forEach { addStyle(it.item, moved[it.start], moved[it.end]) }
        original.getStringAnnotations(0, original.length).forEach { addStringAnnotation(it.tag, it.item, moved[it.start], moved[it.end]) }
        original.getLinkAnnotations(0, original.length).forEach { link ->
            when (val item = link.item) {
                is LinkAnnotation.Url -> addLink(item, moved[link.start], moved[link.end])
                is LinkAnnotation.Clickable -> addLink(item, moved[link.start], moved[link.end])
            }
        }
    }
}

/** The styles that apply at [index], merged in the order they were added. */
private fun AnnotatedString.spanStyleAt(index: Int): SpanStyle =
    spanStyles.filter { index >= it.start && index < it.end }.fold(SpanStyle()) { merged, range -> merged.merge(range.item) }
