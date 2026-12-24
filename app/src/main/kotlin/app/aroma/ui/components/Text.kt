package app.aroma.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import kotlin.math.roundToInt

@Composable
fun Text(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
) {
    val whole = remember(text) { text.breakable() }
    var cut by remember(whole, maxLines) { mutableStateOf<Cut?>(null) }
    androidx.compose.material3.Text(
        text = cut?.at?.let { whole.take(it) + ELLIPSIS } ?: whole,
        modifier = modifier,
        color = color,
        textAlign = textAlign,
        overflow = if (cut == null) TextOverflow.Clip else TextOverflow.Ellipsis,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = { if (maxLines != Int.MAX_VALUE) cut = cut.after(it, whole) },
        style = style,
    )
}

@Composable
fun Text(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val whole = remember(text) { text.breakable() }
    var cut by remember(whole, maxLines) { mutableStateOf<Cut?>(null) }
    androidx.compose.material3.Text(
        text = cut?.at?.let { whole.subSequence(0, it) + AnnotatedString(ELLIPSIS.toString()) } ?: whole,
        maxLines = maxLines,
        overflow = if (cut == null) TextOverflow.Clip else TextOverflow.Ellipsis,
        modifier = modifier,
        color = color,
        textAlign = textAlign,
        onTextLayout = {
            if (maxLines != Int.MAX_VALUE) cut = cut.after(it, whole.text)
            onTextLayout?.invoke(it)
        },
        style = style,
    )
}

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

fun Modifier.figuresCentred(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(width, height) { placeable.place((width - placeable.width) / 2, (height / 2f - middle).roundToInt()) }
    }

fun Modifier.figuresCentredInLine(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(placeable.width, placeable.height) { placeable.place(0, (placeable.height / 2f - middle).roundToInt()) }
    }

private const val FIGURE_HEIGHT = 0.7f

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

internal fun TextMeasurer.longestWord(text: String, style: TextStyle): Int =
    text.breakable().split(' ', '\n', ZERO_WIDTH_SPACE).maxOf { measure(it, style, softWrap = false).size.width }

private data class Cut(val at: Int?, val width: Int)

private fun Cut?.after(layout: TextLayoutResult, whole: String): Cut? {
    val width = layout.layoutInput.constraints.maxWidth
    return when {
        this == null -> if (layout.hasVisualOverflow) Cut(wordEnd(whole, layout), width) else null
        width > this.width -> null
        at != null && layout.hasVisualOverflow -> Cut(previousWordEnd(whole, at), width)
        else -> this
    }
}

private fun wordEnd(text: String, layout: TextLayoutResult): Int? {
    val line = layout.lineCount - 1
    val start = layout.getLineStart(line)
    val end = layout.getLineEnd(line, visibleEnd = true)
    val whole = end < text.length && (text[end].endsWord() || text[end - 1] == ZERO_WIDTH_SPACE)
    return if (whole) trimmed(text, end, start) else previousWordEnd(text, end, start)
}

private fun previousWordEnd(text: String, end: Int, start: Int = 0): Int? {
    val space = (end - 1 downTo start + 1).firstOrNull { text[it].endsWord() } ?: return null
    return trimmed(text, space, start)
}

private fun Char.endsWord() = isWhitespace() || this == ZERO_WIDTH_SPACE

private fun trimmed(text: String, end: Int, start: Int): Int? {
    var at = end
    while (at > start && (text[at - 1].endsWord() || text[at - 1] in TRAILING)) at--
    return at.takeIf { it > start }
}

/** So "Teig, …" becomes "Teig…". */
private const val TRAILING = ",;:–-·"

private const val ELLIPSIS = '…'

private const val ZERO_WIDTH_SPACE = '\u200B'
private const val WORD_JOINER = '\u2060'

private const val NON_BREAKING_HYPHEN = '‑'

/** A compound such as "Zitronen-Baiser" breaks after its hyphen, never in front of it. */
private val JoiningHyphen = Regex("(?<=\\p{L})[-\u2010\u2011](?=\\p{L})")

/** Words of four to seven letters read badly when they are split, as in "Sa-lat". */
private val ShortWord = Regex("(?<![\\p{L}\u2060])\\p{L}(?=\\p{L}{3,6}(?!\\p{L}))")

fun String.breakable(): String = AnnotatedString(this).breakable().text

fun AnnotatedString.breakable(): AnnotatedString {
    val source = text
    val inserts =
        (
            JoiningHyphen.findAll(source).map { it.range.first to ZERO_WIDTH_SPACE } +
                ShortWord.findAll(source).map { it.range.last to WORD_JOINER }
        ).groupBy({ it.first }, { it.second })
    if (inserts.isEmpty() && NON_BREAKING_HYPHEN !in source) return this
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
        original.getLinkAnnotations(0, original.length).forEach { link ->
            when (val item = link.item) {
                is LinkAnnotation.Url -> addLink(item, moved[link.start], moved[link.end])
                is LinkAnnotation.Clickable -> addLink(item, moved[link.start], moved[link.end])
            }
        }
    }
}
