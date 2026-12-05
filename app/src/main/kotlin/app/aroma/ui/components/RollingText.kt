package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.util.lerp
import app.aroma.ui.theme.Motion
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Single-line text that animates only what changed: numbers roll up or down, other words cross-fade.
 * TalkBack reads the whole line as one text.
 */
@Composable
fun RollingText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified) {
    val roll = remember { Rolls(text) }.to(text)
    Layout(
        contents =
            listOf(
                { Part(roll.before, style, color) },
                { Rolling(roll, style, color) },
                { Part(roll.after, style, color) },
            ),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
    ) { (before, middle, after), constraints ->
        // Parts share one line; each gets the width the previous ones leave.
        val bounded = constraints.hasBoundedWidth

        fun room(taken: Int) = if (bounded) Constraints(maxWidth = (constraints.maxWidth - taken).coerceAtLeast(0)) else Constraints()
        val first = before.firstOrNull()?.measure(room(0))
        val start = first?.width ?: 0
        val second = middle.first().measure(room(start))
        val third = after.firstOrNull()?.measure(room(start + second.width))
        val width = (start + second.width + (third?.width ?: 0)).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = maxOf(first?.height ?: 0, second.height, third?.height ?: 0).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            first?.placeRelative(0, 0)
            second.placeRelative(start, 0)
            third?.placeRelative(start + second.width, 0)
        }
    }
}

/** Animates the changed part in layout and draw only, so a roll causes no recomposition. */
@Composable
private fun Rolling(roll: Roll, style: TextStyle, color: Color) {
    val progress = remember(roll) { Animatable(if (roll.settled) 1f else 0f) }
    LaunchedEffect(roll) { progress.animateTo(1f, Motion.state()) }
    Layout(
        contents = listOf({ Part(roll.was, style, color) }, { Part(roll.now, style, color) }),
    ) { (was, now), constraints ->
        val old = was.firstOrNull()?.measure(constraints)
        val new = now.firstOrNull()?.measure(constraints)
        val way = roll.direction
        val gone = progress.value
        // Width changes as fast as the old part fades, so the new part never overlaps what follows.
        val width = lerp(old?.width ?: 0, new?.width ?: 0, (gone / OLD_FADES).coerceAtMost(1f))
        layout(width, maxOf(old?.height ?: 0, new?.height ?: 0)) {
            if (gone < 1f) {
                old?.placeRelativeWithLayer(0, 0) {
                    val shown = progress.value
                    alpha = (1f - shown / OLD_FADES).coerceAtLeast(0f)
                    translationY = -way * Motion.ROLL * size.height * shown
                }
            }
            new?.placeRelativeWithLayer(0, 0) {
                val shown = progress.value
                alpha = shown
                translationY = way * Motion.ROLL * size.height * (1f - shown)
            }
        }
    }
}

/** Fraction of the roll after which the old part is gone, matching an edge fade. */
private val OLD_FADES = Motion.EDGE.toFloat() / Motion.STATE

@Composable
private fun Part(text: String, style: TextStyle, color: Color) {
    if (text.isNotEmpty()) Text(text, style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

/**
 * Last change of a [RollingText]: [now] replaced [was] between [before] and [after].
 * [direction] is 1 or -1 for a number counting up or down, else 0; [settled] marks the initial text.
 */
private class Roll(
    val text: String,
    val before: String,
    val was: String,
    val now: String,
    val after: String,
    val direction: Int,
    val settled: Boolean = false,
)

/** Holds the last shown text to diff against. */
private class Rolls(initial: String) {
    private var last = Roll(initial, before = "", was = "", now = initial, after = "", direction = 0, settled = true)

    fun to(text: String): Roll {
        if (text != last.text) last = change(last.text, text)
        return last
    }
}

/** Diffs by whole words and numbers, so "9" to "10" rolls as one number. */
private fun change(from: String, to: String): Roll {
    val old = Words.findAll(from).map { it.value }.toList()
    val new = Words.findAll(to).map { it.value }.toList()
    var start = 0
    while (start < old.size && start < new.size && old[start] == new[start]) start++
    var end = 0
    while (end < old.size - start && end < new.size - start && old[old.size - 1 - end] == new[new.size - 1 - end]) end++
    val was = old.subList(start, old.size - end).joinToString("")
    val now = new.subList(start, new.size - end).joinToString("")
    val a = was.asFigure()
    val b = now.asFigure()
    return Roll(
        text = to,
        before = new.subList(0, start).joinToString(""),
        was = was,
        now = now,
        after = new.subList(new.size - end, new.size).joinToString(""),
        direction = if (a != null && b != null) sign(b - a).roundToInt() else 0,
    )
}

/** A number with decimal or thousands separators, a word, or any single other character. */
private val Words = Regex("""\d+(?:[.,]\d+)*|\p{L}+|.""", RegexOption.DOT_MATCHES_ALL)

private fun String.asFigure(): Double? = if (Figure.matches(this)) replace(',', '.').toDoubleOrNull() else null

private val Figure = Regex("""\d+(?:[.,]\d+)?""")
