package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.ReadingWidth

/**
 * The widths of two panes side by side: [start] for what is looked up, such as a recipe's ingredients, and [end]
 * for what is read, such as its steps. Each keeps the page margin inside, so their texts stand two margins apart.
 */
@Immutable
data class Panes(val start: Dp, val end: Dp) {
    /** Both together: a head or a bar across the panes keeps to this width. */
    val total: Dp get() = start + end

    companion object {
        private const val START_SHARE = 0.4f

        /** Room for an amount and its ingredient on one line. */
        private val StartMin = 320.dp
        private val StartMax = 480.dp

        /** The start pane takes 40 % of the page's [room], the end pane the rest, up to the reading width. */
        fun of(room: Dp): Panes {
            val start = (room * START_SHARE).coerceIn(StartMin, StartMax)
            return Panes(start, (room - start).coerceAtMost(ReadingWidth))
        }

        /** Two panes of the same width, each at most the reading width, as for Home's two columns of boxes. */
        fun even(room: Dp): Panes {
            val each = (room / 2).coerceAtMost(ReadingWidth)
            return Panes(each, each)
        }
    }
}

/** Sets [start] and [end] side by side at their [panes] widths, the pair centred in the page. */
@Composable
fun TwoPanes(panes: Panes, start: @Composable () -> Unit, end: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxSize()
            .wrapContentWidth(),
    ) {
        Box(
            Modifier
                .width(panes.start)
                .fillMaxHeight(),
        ) { start() }
        Box(
            Modifier
                .width(panes.end)
                .fillMaxHeight(),
        ) { end() }
    }
}
