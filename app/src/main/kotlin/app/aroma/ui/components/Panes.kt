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

@Immutable
data class Panes(val start: Dp, val end: Dp) {
    val total: Dp get() = start + end

    companion object {
        private const val START_SHARE = 0.4f
        private val StartMin = 320.dp
        private val StartMax = 480.dp

        /** Less than this beside the panes would look like a mistake, so the second one takes it. */
        private val LeastRest = 128.dp

        fun of(room: Dp): Panes {
            val start = (room * START_SHARE).coerceIn(StartMin, StartMax)
            val rest = room - start
            return Panes(start, if (rest - ReadingWidth < LeastRest) rest else ReadingWidth)
        }
    }
}

@Composable
fun TwoPanes(panes: Panes, start: @Composable () -> Unit, end: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxSize().wrapContentWidth()) {
        Box(Modifier.width(panes.start).fillMaxHeight()) { start() }
        Box(Modifier.width(panes.end).fillMaxHeight()) { end() }
    }
}
