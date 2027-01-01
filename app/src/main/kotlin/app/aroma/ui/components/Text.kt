package app.aroma.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLayoutInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import app.aroma.core.format.NO_BREAK_SPACE
import java.util.TreeMap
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
) = Text(remember(text) { AnnotatedString(text) }, style, modifier, color, textAlign, softWrap, maxLines, minLines)

/** [evenly] is for a title whose lines should have the same length, even if one of them then ends with a word such as "zum". */
@Composable
fun Text(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    evenly: Boolean = false,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val set = style.setIn(textAlign)
    val locales = LocalLocaleList.current
    val bonds =
        remember(text, set.lineBreak, set.fontSize, LocalDensity.current, maxLines, evenly, locales) {
            Bonds(if (maxLines > 1) text.bound(set.isBalanced, evenly) else listOf(text.breakable()), locales)
        }
    val whole = bonds.text
    val words = remember(bonds, whole) { WholeWords() }
    val cut = remember(bonds, whole) { Cut(whole, locales) }
    androidx.compose.material3.Text(
        text = cut.text,
        // TalkBack and braille displays get all the words, without the marks for line breaks.
        modifier = modifier.semantics { this.text = text },
        color = color,
        textAlign = textAlign,
        overflow = if (cut.isCut) TextOverflow.Ellipsis else TextOverflow.Clip,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = {
            if (bonds.fit(it)) {
                words.check(it)
                if (maxLines != Int.MAX_VALUE) cut.check(it)
            }
            onTextLayout?.invoke(it)
        },
        style = words.styled(set),
    )
}

/** Centred lines are about the same length, so none of them holds a single word. */
private fun TextStyle.setIn(align: TextAlign?): TextStyle = if (align == TextAlign.Center) copy(lineBreak = LineBreak.Heading) else this

private val TextStyle.isBalanced: Boolean get() = lineBreak == LineBreak.Heading

/**
 * The words of a text that belong together stay on one line, as long as that takes no line more. A dialog is measured with more
 * than one width each time. So this and the classes below keep what they found out about each, or they would never come to rest.
 */
@Stable
private class Bonds(private val ways: List<AnnotatedString>, private val locales: LocaleList) {
    private var way by mutableIntStateOf(0)

    /** For each way the widest room it is known to be wrong for. */
    private val tooNarrow = IntArray(ways.size) { -1 }

    val text: AnnotatedString get() = ways[way]

    /** Whether the text is set in the way that is right for its room. One that is cut is set in the last. */
    fun fit(layout: TextLayoutResult): Boolean {
        val last = ways.lastIndex
        if (last == 0) return true
        val width = layout.layoutInput.constraints.maxWidth
        val set = ways.indexOf(layout.layoutInput.text).let { if (it < 0) last else it }
        if (set < last && width > tooNarrow[set] && !layout.keeps(ways.last())) tooNarrow[set] = width
        val right = (0 until last).firstOrNull { width > tooNarrow[it] } ?: last
        // Only written, never read here: a change of what was read while measuring has it all measured again.
        way = right
        return right == set
    }

    private fun TextLayoutResult.keeps(apart: AnnotatedString): Boolean =
        !hasVisualOverflow && !splitsWord() && !splitsBond() && (lineCount == 1 || lineCount <= layoutInput.linesOf(apart, locales))
}

/**
 * The ways to set a text, from the one that keeps most together to the one that breaks wherever it may. In a title a compound
 * stays whole, and a small word stands in front of the next one: "Rote Curry-Suppe / mit Kokos". Other texts don't end with a
 * single word on a line of its own.
 */
private fun AnnotatedString.bound(balanced: Boolean, evenly: Boolean): List<AnnotatedString> =
    if (balanced && evenly) {
        listOf(breakable(together = true), breakable(), AnnotatedString(text.replace(NO_BREAK_SPACE, ' ')).breakable()).distinct()
    } else if (balanced) {
        listOf(
            breakable(together = true, LeadingWord),
            breakable(tied = LeadingWord),
            breakable(together = true),
            breakable(),
        ).distinct()
    } else if (text.count { it == ' ' } >= LONG_TEXT) {
        listOf(breakable(tied = LastWord), breakable())
    } else {
        listOf(breakable())
    }

/** In spaces. A shorter text fits on one line, or breaks wherever it has to. */
private const val LONG_TEXT = 5

private fun TextLayoutInput.linesOf(text: AnnotatedString, locales: LocaleList): Int =
    measurer(locales).measure(text, style, constraints = constraints).lineCount

/** Words stay whole. Only where one is wider than its line, the text is hyphenated. */
@Stable
private class WholeWords {
    private var hyphenates by mutableStateOf(false)

    /** The widest room known to be too narrow for a word. */
    private var tooNarrow = -1

    fun check(layout: TextLayoutResult) {
        val width = layout.layoutInput.constraints.maxWidth
        if (width > tooNarrow && layout.layoutInput.style.hyphens != Hyphens.Auto && layout.splitsWord()) tooNarrow = width
        hyphenates = width <= tooNarrow
    }

    fun styled(style: TextStyle): TextStyle = if (hyphenates) style.copy(hyphens = Hyphens.Auto) else style
}

private fun TextLayoutResult.splitsWord(): Boolean {
    val text = layoutInput.text
    return (0 until lineCount - 1).any { line ->
        val end = getLineEnd(line)
        end in 1 until text.length && text[end - 1].isPartOfWord() && text[end].isPartOfWord()
    }
}

/** Words that belong together but are too long for one line are parted anywhere, even in front of a comma. */
private fun TextLayoutResult.splitsBond(): Boolean {
    val text = layoutInput.text.text
    return (0 until lineCount - 1).any { line ->
        val end = getLineEnd(line)
        if (end !in 1 until text.length || text[end - 1] in Breaks) return@any false
        val start = text.lastIndexOfAny(Breaks, end - 1) + 1
        val next = text.indexOfAny(Breaks, end).let { if (it < 0) text.length else it }
        text.indexOf(NO_BREAK_SPACE, start) in start until next
    }
}

private val Breaks = charArrayOf(' ', '\n', ZERO_WIDTH_SPACE)

private fun Char.isPartOfWord() = isLetterOrDigit() || this == SOFT_HYPHEN || this == WORD_JOINER

@Composable
fun BalancedText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    evenly: Boolean = false,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val widest = constraints.maxWidth
        val balanced = remember(text, style, evenly, widest) { balance(measurer, text, style, evenly, widest) }
        Text(
            remember(text) { AnnotatedString(text) },
            style,
            if (balanced != null) Modifier.width(with(LocalDensity.current) { balanced.toDp() }) else Modifier,
            evenly = evenly,
            onTextLayout = onTextLayout,
        )
    }
}

fun Modifier.figuresCentred(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(width, height) { placeable.place((width - placeable.width) / 2, (height / 2f - middle).roundToInt()) }
    }

private const val FIGURE_HEIGHT = 0.75f

private fun balance(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    evenly: Boolean,
    widest: Int,
): Int? {
    val ways = AnnotatedString(text).bound(style.isBalanced, evenly).map { it.text }
    if (widest == Constraints.Infinity || measurer.longestWord(ways.last(), style) > widest) return null

    fun String.lines(width: Int) = measurer.measure(this, style, constraints = Constraints(maxWidth = width)).lineCount
    val lines = ways.last().lines(widest)
    val set = ways.first { it == ways.last() || (measurer.longestWord(it, style) <= widest && it.lines(widest) <= lines) }
    if (lines < 2) return null
    var tooNarrow = measurer.longestWord(set, style) - 1
    var fits = widest
    while (fits - tooNarrow > 1) {
        val middle = (tooNarrow + fits) / 2
        if (set.lines(middle) > lines) tooNarrow = middle else fits = middle
    }
    return fits
}

/** The first of [sizes] that splits no word of the [title] and needs no more than [lines] lines. */
@Composable
internal fun wholeWordStyle(title: String, width: Dp, sizes: List<TextStyle>, lines: Int = Int.MAX_VALUE): TextStyle {
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { width.roundToPx() }

    fun linesOf(style: TextStyle) = measurer.measure(title.breakable(), style, constraints = Constraints(maxWidth = room)).lineCount
    return remember(title, sizes, measurer, room, lines) {
        sizes.firstOrNull { measurer.longestWord(title, it) <= room && (lines == Int.MAX_VALUE || linesOf(it) <= lines) } ?: sizes.last()
    }
}

/**
 * The first of [sizes] in which [text] fits into [height] without splitting a word, or else into [otherwise]. Only a word
 * wider than the line is split.
 */
@Composable
internal fun fittedStyle(
    text: String,
    width: Dp,
    height: Dp,
    sizes: List<TextStyle>,
    otherwise: Dp = height,
): TextStyle {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val settings =
        remember(text, sizes, measurer, density, width) {
            val room = with(density) { width.roundToPx() }
            sizes.map { Setting(it, text, room, measurer) }
        }

    fun fitting(room: Dp) = with(density) { room.toPx() }.let { most -> settings.firstOrNull { it.height <= most && it.keepsWords } }
    val fitted = fitting(height) ?: fitting(otherwise) ?: settings.lastOrNull { it.keepsWords } ?: settings.last()
    return fitted.style
}

/** A text in one size, measured only when it is asked for: the height costs one layout, the words one each. */
private class Setting(
    val style: TextStyle,
    text: String,
    room: Int,
    measurer: TextMeasurer,
) {
    val height by lazy(LazyThreadSafetyMode.NONE) { measurer.heightOf(text, style, room) }
    val keepsWords by lazy(LazyThreadSafetyMode.NONE) { measurer.longestWord(text, style) <= room }
}

internal fun TextMeasurer.heightOf(text: String, style: TextStyle, width: Int): Int =
    measure(text.breakable(), style, constraints = Constraints(maxWidth = width)).size.height

internal fun TextMeasurer.longestWord(text: String, style: TextStyle): Int =
    text
        .breakable()
        .split(' ', '\n', ZERO_WIDTH_SPACE)
        .distinct()
        .maxOf { measure(it, style, softWrap = false).size.width }

/** Cuts the [whole] text after a word where it has more lines than it may. */
@Stable
private class Cut(private val whole: AnnotatedString, private val locales: LocaleList) {
    private var at by mutableStateOf<Int?>(null)

    /** True even if there is no word to cut it after. Then the last one on the line is cut. */
    var isCut by mutableStateOf(false)
        private set

    /** Where the text ends in rooms that are too small for all of it, by their width. */
    private val ends = TreeMap<Int, Int?>()

    val text: AnnotatedString get() = at?.let { whole.subSequence(0, it) + AnnotatedString(ELLIPSIS.toString()) } ?: whole

    /** What had to be cut in a wider room is tried first in a smaller one. */
    fun check(layout: TextLayoutResult) {
        val width = layout.layoutInput.constraints.maxWidth
        val set = layout.layoutInput.text
        val known = ends.ceilingEntry(width)
        val end = known?.value
        if (layout.hasVisualOverflow) {
            if (known == null && set == whole) {
                ends[width] = wordEnd(whole.text, layout.filled(locales))
            } else if (end != null && set != whole && set.length == end + 1) {
                ends[width] = previousWordEnd(whole.text, end)
            }
        }
        val now = ends.ceilingEntry(width)
        isCut = now != null
        at = now?.value
    }
}

/** The same text with as many words on every line as it holds, so that no more of it is cut than has to be. */
private fun TextLayoutResult.filled(locales: LocaleList): TextLayoutResult {
    if (!layoutInput.style.isBalanced) return this
    val style = layoutInput.style.copy(lineBreak = LineBreak.Simple)
    return with(layoutInput) { measurer(locales).measure(text, style, overflow, softWrap, maxLines, constraints = constraints) }
}

private fun TextLayoutInput.measurer(locales: LocaleList) =
    TextMeasurer(fontFamilyResolver, locales, density, layoutDirection, cacheSize = 0)

internal fun wordEnd(text: String, layout: TextLayoutResult): Int? {
    val line = layout.lineCount - 1
    val start = layout.getLineStart(line)
    val end = layout.getLineEnd(line, visibleEnd = true)
    val whole = end < text.length && (text[end].endsWord() || text[end - 1] == ZERO_WIDTH_SPACE)
    return if (whole) trimmed(text, end, start) else previousWordEnd(text, end, start)
}

internal fun previousWordEnd(text: String, end: Int, start: Int = 0): Int? {
    val space = (end - 1 downTo start + 1).firstOrNull { text[it].endsWord() } ?: return null
    return trimmed(text, space, start)
}

private fun Char.endsWord() = isWhitespace() || this == ZERO_WIDTH_SPACE

private fun trimmed(text: String, end: Int, start: Int): Int? {
    var at = end
    while (at > start && (text[at - 1].endsWord() || text[at - 1] in TRAILING)) at--
    val leading = LeadingOn.find(text.substring(0, at))
    return if (leading != null) trimmed(text, leading.range.first, start = 0) else at.takeIf { it > start }
}

/** So "Teig, …" becomes "Teig…". */
private const val TRAILING = ",;:–-·"

/** Words that only lead on to the next one. */
private const val LEADING =
    "und|oder|mit|ohne|für|fürs|in|im|ins|an|am|auf|aus|bei|beim|nach|vom|von|zu|zum|zur|and|or|with|for|on|at|of|from|to|the|a"

/** Such a word is left out as well where a text is cut, so "Nudeln mit …" becomes "Nudeln…". Some have a joiner in them. */
private val LeadingOn =
    Regex("\\s(?:${LEADING.split('|').joinToString("|") { it.take(1) + "$WORD_JOINER?" + it.drop(1) }})$", RegexOption.IGNORE_CASE)

/** A match ends with the space that is not to be broken. */
private val LeadingWord = Regex("(?<![\\p{L}\\p{N}-])(?:$LEADING) (?=\\S)", RegexOption.IGNORE_CASE)

private val LastWord = Regex(" (?=\\S+$)", RegexOption.MULTILINE)

internal const val ELLIPSIS = '…'

internal const val ZERO_WIDTH_SPACE = '\u200B'
internal const val WORD_JOINER = '\u2060'
private const val SOFT_HYPHEN = '\u00AD'

private const val NON_BREAKING_HYPHEN = '‑'

/** A compound such as "Zitronen-Baiser" breaks after its hyphen, never in front of it. */
private val JoiningHyphen = Regex("(?<=\\p{L})[-\u2010\u2011](?=\\p{L})")

/** Words of four to seven letters read badly when they are split, as in "Sa-lat". */
private val ShortWord = Regex("(?<![\\p{L}\u2060])\\p{L}(?=\\p{L}{3,6}(?!\\p{L}))")

fun String.breakable(): String = AnnotatedString(this).breakable().text

/**
 * With the marks that say where a line may break. [together] keeps it from breaking after a hyphen, and [tied] from breaking at
 * the space at the end of a match.
 */
fun AnnotatedString.breakable(together: Boolean = false, tied: Regex? = null): AnnotatedString {
    val source = text
    val ties =
        tied
            ?.findAll(source)
            ?.map { it.range.last }
            ?.toSet()
            .orEmpty()
    val inserts =
        (
            JoiningHyphen.findAll(source).map { it.range.first to if (together) WORD_JOINER else ZERO_WIDTH_SPACE } +
                ShortWord.findAll(source).map { it.range.last to WORD_JOINER }
        ).groupBy({ it.first }, { it.second })
    if (inserts.isEmpty() && ties.isEmpty() && NON_BREAKING_HYPHEN !in source) return this
    val moved = IntArray(source.length + 1)
    val built = StringBuilder(source.length + inserts.size)
    source.forEachIndexed { index, char ->
        moved[index] = built.length
        built.append(
            when {
                char == NON_BREAKING_HYPHEN -> '-'
                index in ties -> NO_BREAK_SPACE
                else -> char
            },
        )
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
        original.getStringAnnotations(0, original.length).forEach {
            addStringAnnotation(it.tag, it.item, moved[it.start], moved[it.end])
        }
    }
}
