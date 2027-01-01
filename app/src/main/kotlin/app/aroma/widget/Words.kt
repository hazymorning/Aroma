package app.aroma.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.layout.height
import androidx.glance.unit.ColorProvider
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.ui.components.ELLIPSIS
import app.aroma.ui.components.WORD_JOINER
import app.aroma.ui.components.ZERO_WIDTH_SPACE
import app.aroma.ui.components.breakable
import app.aroma.ui.components.drawStrike
import app.aroma.ui.components.initialOf
import app.aroma.ui.components.longestWord
import app.aroma.ui.components.previousWordEnd
import app.aroma.ui.components.wordEnd
import app.aroma.ui.theme.AromaTypography
import app.aroma.ui.theme.LightColors
import app.aroma.ui.theme.textLocale
import kotlin.math.ceil
import kotlin.math.min

/** Words in lines, set in the first ink unless a part of them has the second. */
internal class Words(
    val text: String,
    val isWhole: Boolean,
    private val isHyphenated: Boolean,
    val layout: TextLayoutResult,
    private val density: Density,
) {
    private val lines = 0 until layout.lineCount
    private val style = layout.layoutInput.style
    private val em = with(density) { style.fontSize.toPx() }
    private val start = lines.minOf(layout::getLineLeft) - em * reach()
    private val end = lines.maxOf(layout::getLineRight)

    val fontSize: TextUnit get() = style.fontSize

    /** The text as it stands there, cut where it is too long. */
    val shown: String get() = layout.layoutInput.text.text

    /** All of the text is there, and no word is split. */
    val keepsWords: Boolean get() = isWhole && !isHyphenated
    val isOnOneLine: Boolean get() = isWhole && layout.lineCount == 1

    val width: Dp = with(density) { (end - start).toDp() }
    val height: Dp = with(density) { layout.size.height.toDp() }
    val baseline: Dp = with(density) { layout.firstBaseline.toDp() }

    /** A number has neither accents nor tails and needs less room than a line has for them. */
    val figureHeight: Dp = with(density) { (em * (FIGURES + OVERSHOOT)).toDp() }

    /** How far letters reach to the left of their line: the tail of a j does, and so do slanted letters. */
    private fun reach(): Float =
        when {
            style.fontStyle == FontStyle.Italic -> SLANT
            lines.any { layout.layoutInput.text.getOrNull(layout.getLineStart(it)) == 'j' } -> TAIL
            else -> 0f
        }

    /** The room that the letters of each line take up on a page where the words start at [left] and [top]. */
    fun boxes(left: Dp, top: Dp): List<DpRect> =
        with(density) {
            lines.map { line ->
                val baseline = top + layout.getLineBaseline(line).toDp()
                DpRect(
                    left = left + (layout.getLineLeft(line) - start).toDp(),
                    top = baseline - (em * ASCENDERS).toDp(),
                    right = left + (layout.getLineRight(line) - start).toDp(),
                    bottom = baseline + (em * DESCENDERS).toDp(),
                )
            }
        }

    /** With [bleed] pixels of room at the left, where the pen that strikes the words through comes down. */
    fun picture(context: Context, struck: Boolean = false, bleed: Int = 0): InkPicture =
        context.sheet(bleed, top = 0f, layout.size.height) {
            drawText(layout)
            if (struck) drawStrike(layout, progress = 1f, Ink.Second)
        }

    fun figures(context: Context): InkPicture =
        context.sheet(bleed = 0, layout.firstBaseline - em * FIGURES, ceil(em * (FIGURES + OVERSHOOT)).toInt()) { drawText(layout) }

    private fun Context.sheet(bleed: Int, top: Float, height: Int, draw: DrawScope.() -> Unit): InkPicture =
        inkPicture(IntSize(bleed + ceil(end - start + em * OVERHANG).toInt(), height)) {
            translate(left = bleed - start, top = -top, block = draw)
        }
}

/** Sets words in the app's own fonts and by its own rules. A launcher can't load those fonts, so a widget shows words as pictures. */
internal class Typesetter(private val context: Context) {
    private val locales = textLocale(context.locale)
    private val density = Density(context)
    private val measurer = TextMeasurer(createFontFamilyResolver(context), locales, density, LayoutDirection.Ltr)
    private val lineHeights = HashMap<TextStyle, Pair<Int, Int>>()
    val type = AromaTypography(LightColors, locales)

    fun set(
        text: String,
        style: TextStyle,
        width: Dp,
        lines: Int = 1,
        centred: Boolean = false,
    ): Words = set(AnnotatedString(text), style, width, lines, centred)

    fun set(
        text: AnnotatedString,
        style: TextStyle,
        width: Dp,
        lines: Int = 1,
        centred: Boolean = false,
    ): Words = Setting(text, context.pixels(width), centred, smallest = null) { lines }.set(listOf(style))

    /**
     * Sets [text] in the first of [styles] in which it fits into the [width] and as many [lines] as that style may take. If it fits in none
     * of them, it is cut after a word. A word that is wider than a line gets a little smaller first, or as small as the [smallest] type.
     */
    fun set(
        text: AnnotatedString,
        styles: List<TextStyle>,
        width: Dp,
        centred: Boolean = false,
        smallest: Dp = Dp.Infinity,
        lines: (TextStyle) -> Int,
    ): Words = Setting(text, context.pixels(width), centred, smallest, lines).set(styles)

    /**
     * Names on one page have one size: the [large] one if all of them keep their words in it, and otherwise the [small] one, or as much
     * less as the longest word needs.
     */
    fun styleForAll(
        names: List<String>,
        large: TextStyle,
        small: TextStyle,
        width: Dp,
        lines: Int,
    ): TextStyle {
        if (names.all { set(it, large, width, lines).keepsWords }) return large
        val sizes = names.map { set(AnnotatedString(it), listOf(small), width) { lines }.fontSize.value / small.fontSize.value }
        return small.scaled(sizes.min())
    }

    /** How many lines of a [style] go into a [height]. */
    fun linesIn(height: Dp, style: TextStyle): Int {
        val (first, next) = lineHeights(style)
        return (context.pixels(height) - first).floorDiv(next) + 1
    }

    /** The letter for a dish without a photo, [height] pixels high. */
    fun letter(name: String, height: Float): TextLayoutResult? {
        val initial = initialOf(name, context.locale) ?: return null
        val size = with(density) { height.toSp() }
        return measurer.measure(initial, type.monogram.copy(fontSize = size, lineHeight = size, color = OnPicture.ink.copy(alpha = 0.5f)))
    }

    /** In pixels, the first line and what each further one adds. Measured, as high letters and large type need more than the style says. */
    private fun lineHeights(style: TextStyle): Pair<Int, Int> =
        lineHeights.getOrPut(style) {
            val first = measurer.measure("x", style).size.height
            first to measurer.measure("x\nx", style).size.height - first
        }

    private inner class Setting(
        private val text: AnnotatedString,
        width: Int,
        private val isCentred: Boolean,
        private val smallest: Dp?,
        private val lines: (TextStyle) -> Int,
    ) {
        private val room = width.coerceAtLeast(1)
        private val whole = text.breakable()

        fun set(styles: List<TextStyle>): Words {
            val roomy = styles.filter { lines(it) > 0 }.ifEmpty { styles.takeLast(1) }
            for (style in roomy) {
                val layout = measure(style)
                if (layout.isWhole && (layout.lineCount == 1 || !isTooWide(style))) return wordsOf(withCompounds(style, layout) ?: layout)
            }
            val last = roomy.last()
            val isTooWide = isTooWide(last)
            val smaller = smallest?.let { smaller(last, it) }.orEmpty()
            if (isTooWide) {
                smaller
                    .firstOrNull()
                    ?.let { measure(it) }
                    ?.takeIf { it.isWhole }
                    ?.let { return wordsOf(it) }
            }
            for (style in roomy) {
                val layout = if (isTooWide(style)) measure(style, isHyphenated = true, splittable(style)) else continue
                if (layout.isWhole) return wordsOf(layout, isHyphenated = true)
            }
            val cut = cut(last)
            val smallerCut = if (cut == null || isTooWide) smaller.firstNotNullOfOrNull { cut(it) } else null
            return listOfNotNull(cut, smallerCut).maxByOrNull { it.shown.length }
                ?: cut(last, isHyphenated = true, splittable(last))
                ?: wordsOf(measure(last, isHyphenated = true, overflow = TextOverflow.Ellipsis), isWhole = false)
        }

        /** As many words as there is room for, or nothing if there is none for a whole word. */
        private fun cut(style: TextStyle, isHyphenated: Boolean = false, words: AnnotatedString = whole): Words? {
            var end = wordEnd(words.text, measure(style, isHyphenated, words))
            while (end != null) {
                val some = words.cutAt(end)
                val layout = measure(style, isHyphenated, some)
                val keepsWords = isHyphenated || measurer.longestWord(some.text, style) <= room
                if (layout.isWhole) return if (keepsWords) wordsOf(layout, isWhole = false, isHyphenated) else null
                end = previousWordEnd(words.text, end)
            }
            return null
        }

        /**
         * The text without the marks that hold it together. Words that fit into a line still stay whole: they are marked as being in no
         * language, which has no rules for splitting them.
         */
        private fun splittable(style: TextStyle): AnnotatedString =
            buildAnnotatedString {
                val spaced = AnnotatedString(whole.text.replace(NoBreakSpaces, " "), whole.spanStyles)
                var start = 0
                for (part in spaced.text.split(WORD_JOINER)) {
                    append(spaced.subSequence(start, start + part.length))
                    start += part.length + 1
                }
                Word.findAll(toAnnotatedString().text).forEach {
                    if (measurer.longestWord(it.value, style) <= room) addStyle(NoLanguage, it.range.first, it.range.last + 1)
                }
            }

        /** "Curry-Suppe" breaks after its hyphen only where that saves a line. */
        private fun withCompounds(style: TextStyle, broken: TextLayoutResult): TextLayoutResult? {
            if (broken.lineCount == 1 || ZERO_WIDTH_SPACE !in whole.text) return null
            val compounds = AnnotatedString(whole.text.replace(ZERO_WIDTH_SPACE, WORD_JOINER), whole.spanStyles)
            if (measurer.longestWord(compounds.text, style) > room) return null
            return measure(style, words = compounds).takeIf { it.isWhole && it.lineCount == broken.lineCount }
        }

        /**
         * The sizes for a word that is a little too wide for its line, alone or with the dots after it. Set a little smaller, it is easier
         * to read than split or cut. Large letters get narrower in steps, so it can take a few tries.
         */
        private fun smaller(style: TextStyle, smallest: Dp): Sequence<TextStyle> {
            val share = (room / measurer.longestWord(whole.text, style).toFloat()).coerceAtMost(1f)
            val least = min(SMALLEST_SHARE, with(density) { smallest.toPx() / style.fontSize.toPx() })
            return generateSequence(share * STEP) { it * STEP }
                .takeWhile { it >= least }
                .map { style.scaled(it) }
                .dropWhile { isTooWide(it) }
        }

        private fun isTooWide(style: TextStyle) = measurer.longestWord(whole.text, style) > room

        private fun measure(
            style: TextStyle,
            isHyphenated: Boolean = false,
            words: AnnotatedString = whole,
            overflow: TextOverflow = TextOverflow.Clip,
        ) = measurer.measure(
            text = words,
            style =
                style.copy(
                    color = Ink.First,
                    hyphens = if (isHyphenated) Hyphens.Auto else style.hyphens,
                    textAlign = if (isCentred) TextAlign.Center else TextAlign.Unspecified,
                ),
            overflow = overflow,
            maxLines = lines(style).coerceAtLeast(1),
            constraints = Constraints(maxWidth = room),
        )

        private val TextLayoutResult.isWhole: Boolean get() = !hasVisualOverflow

        private fun wordsOf(layout: TextLayoutResult, isWhole: Boolean = true, isHyphenated: Boolean = false) =
            Words(text.text, isWhole, isHyphenated, layout, density)
    }
}

private fun TextStyle.scaled(share: Float) = copy(fontSize = fontSize * share, lineHeight = lineHeight * share)

/** The dots look like the word before them. */
private fun AnnotatedString.cutAt(end: Int): AnnotatedString =
    buildAnnotatedString {
        append(this@cutAt.subSequence(0, end))
        spanStyles.filter { it.start < end && end <= it.end }.forEach { pushStyle(it.item) }
        append(ELLIPSIS)
    }

private val Word = Regex("[^ \\n$ZERO_WIDTH_SPACE]+")
private val NoBreakSpaces = Regex("[$NO_BREAK_SPACE$NARROW_NO_BREAK_SPACE]")
private val NoLanguage = SpanStyle(localeList = LocaleList("zxx"))

@Composable
internal fun rememberTypesetter(): Typesetter {
    val context = LocalContext.current
    return remember(context) { Typesetter(context) }
}

@Composable
internal fun WordsImage(words: Words, color: ColorProvider, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    val picture = remember(words) { words.picture(context) }
    InkImage(picture, color, modifier.height(words.height), description = words.text)
}

/** The least size of a word that is set smaller to fit, as a share of its style's, and how far one try is from the next. */
private const val SMALLEST_SHARE = 0.79f
private const val STEP = 0.99f

/** In shares of the font size. */
private const val ASCENDERS = 0.74f
private const val DESCENDERS = 0.24f
private const val FIGURES = 0.78f
private const val OVERSHOOT = 0.03f
private const val OVERHANG = 0.1f
private const val SLANT = 0.04f
private const val TAIL = 0.13f
