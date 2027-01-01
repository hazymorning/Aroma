package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.util.lerp
import app.aroma.core.format.toNumberOrNull
import app.aroma.ui.theme.Motion
import kotlin.math.roundToInt
import kotlin.math.sign

@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    val roll = remember { Rolls(text) }.to(text)
    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        Part(roll.before, style, color)
        Rolling(roll, style, color)
        Part(roll.after, style, color)
    }
}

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
        val width = lerp(old?.width ?: 0, new?.width ?: 0, (gone / OLD_FADES).coerceAtMost(1f))
        // Without this, words beside the number lose the line they stand on once it has changed.
        val line = (new ?: old)?.get(FirstBaseline)
        val lines: Map<AlignmentLine, Int> = if (line != null) mapOf(FirstBaseline to line) else emptyMap()
        layout(width, maxOf(old?.height ?: 0, new?.height ?: 0), lines) {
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

private val OLD_FADES = Motion.EDGE.toFloat() / Motion.STATE

@Composable
private fun Part(text: String, style: TextStyle, color: Color) {
    if (text.isNotEmpty()) Text(text, style = style, color = color, maxLines = 1, softWrap = false)
}

private class Roll(
    val text: String,
    val before: String,
    val was: String,
    val now: String,
    val after: String,
    val direction: Int,
    val settled: Boolean = false,
)

private class Rolls(initial: String) {
    private var last = Roll(initial, before = "", was = "", now = initial, after = "", direction = 0, settled = true)

    fun to(text: String): Roll {
        if (text != last.text) last = change(last.text, text)
        return last
    }
}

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

private val Words = Regex("""\d+(?:[.,]\d+)*|\p{L}+|.""", RegexOption.DOT_MATCHES_ALL)

private fun String.asFigure(): Double? = takeIf(Figure::matches)?.toNumberOrNull()

private val Figure = Regex("""\d+(?:[.,]\d+)?""")
