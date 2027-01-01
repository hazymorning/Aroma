package app.aroma.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion

/** What is done gets a line through it, one row of words after the other. [progress] is how far the line has come. */
@Composable
internal fun StruckText(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = text,
        style = style,
        color = color,
        onTextLayout = { layout = it },
        modifier =
            modifier.drawWithContent {
                drawContent()
                layout?.let { drawStrike(it, progress(), color) }
            },
    )
}

/** Words that name ingredients. The ones that are [checked] get a line where they stand. */
@Composable
internal fun NamingText(text: AnnotatedString, checked: Set<Int>, style: TextStyle, modifier: Modifier = Modifier) {
    val named = remember(text) { text.getStringAnnotations(NAMED, 0, text.length).map { it.item.toInt() }.distinct() }
    val strikes =
        named.associateWith { ingredient ->
            key(ingredient) { animateFloatAsState(if (ingredient in checked) 1f else 0f, Motion.state(), label = "namedStrike") }
        }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val ink = AromaTheme.colors.ink
    Text(
        text = text,
        style = style,
        onTextLayout = { layout = it },
        modifier =
            modifier.drawWithContent {
                drawContent()
                val set = layout ?: return@drawWithContent
                val words = set.layoutInput.text
                words.getStringAnnotations(NAMED, 0, words.length).forEach {
                    drawStrike(set, strikes[it.item.toInt()]?.value ?: 0f, ink, it.start, it.end)
                }
            },
    )
}

/** Marks what [words] writes as the name of the [ingredient] for a NamingText. */
internal inline fun AnnotatedString.Builder.naming(ingredient: Int, words: AnnotatedString.Builder.() -> Unit) {
    pushStringAnnotation(NAMED, ingredient.toString())
    words()
    pop()
}

internal const val NAMED = "named"

internal fun DrawScope.drawStrike(
    layout: TextLayoutResult,
    progress: Float,
    color: Color,
    start: Int = 0,
    end: Int = layout.layoutInput.text.length,
) {
    if (progress <= 0f || start >= end) return
    val em =
        layout.layoutInput.style.fontSize
            .toPx()
    val stretches = (layout.getLineForOffset(start)..layout.getLineForOffset(end - 1)).mapNotNull { layout.stretch(it, start, end) }
    var remaining = progress * stretches.sumOf { (it.right - it.left).toDouble() }.toFloat()
    for (stretch in stretches) {
        if (remaining <= 0f) return
        val length = minOf(remaining, stretch.right - stretch.left)
        val y = layout.getLineBaseline(stretch.line) - em * STRIKE_CENTER
        val rtl = layout.getParagraphDirection(layout.getLineStart(stretch.line)) == ResolvedTextDirection.Rtl
        val from = if (rtl) stretch.right else stretch.left
        drawLine(color, Offset(from, y), Offset(if (rtl) from - length else from + length, y), strokeWidth = StrikeWidth.toPx())
        remaining -= length
    }
}

private class Stretch(val line: Int, val left: Float, val right: Float)

/** Where the words from [start] to [end] stand in this [line]. */
private fun TextLayoutResult.stretch(line: Int, start: Int, end: Int): Stretch? {
    val first = maxOf(start, getLineStart(line))
    val last = minOf(end, getLineEnd(line, visibleEnd = true)) - 1
    if (last < first) return null
    val from = getBoundingBox(first)
    val to = getBoundingBox(last)
    return Stretch(line, minOf(from.left, to.left), maxOf(from.right, to.right))
}

private val StrikeWidth = 1.25.dp

/** Above the line the letters stand on, in parts of their size. */
private const val STRIKE_CENTER = 0.27f
