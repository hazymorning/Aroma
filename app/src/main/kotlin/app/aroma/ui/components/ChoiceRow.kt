package app.aroma.ui.components

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.flow.first

/**
 * One of a few, on one line. It starts on the margin of the page, and what has no room there runs off the edge of the
 * window. If something else stands before the row, there is no such edge, so [startFades].
 */
@Composable
internal fun ChoiceRow(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    startFades: Boolean = false,
) {
    val choose = choosing(selectedIndex, onSelect)
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex) { state.showWhole(selectedIndex) }
    BoxWithConstraints(modifier.selectableGroup().asHighAsPills().then(if (startFades) Modifier.fadingStart() else Modifier)) {
        val inset = PageMargin + (maxWidth - ReadingWidth).coerceAtLeast(0.dp) / 2
        Carousel(state, inset, gap = gapThatCuts(options, edge = maxWidth - inset), middle = TouchTarget / 2) {
            itemsIndexed(options) { index, option -> Pill(option, index == selectedIndex, Role.RadioButton, { choose(index) }) }
        }
    }
}

/**
 * Where the [edge] of the window would fall between two pills, they stand further apart, so that it cuts one of them.
 * Otherwise the row would look as if it ended there.
 */
@Composable
private fun gapThatCuts(options: List<String>, edge: Dp): Dp {
    val measurer = rememberTextMeasurer()
    val style = AromaTheme.type.label
    return with(LocalDensity.current) {
        remember(options, edge, style, measurer) {
            val least = PillGap.roundToPx()
            val end = edge.roundToPx()
            val pills = options.map { measurer.measure(it, style).size.width + PillPadding.roundToPx() * 2 }

            fun cuts(gap: Int): Boolean {
                val starts = pills.runningFold(0) { start, pill -> start + pill + gap }
                return pills.zip(starts).any { (pill, start) -> end - start in least..pill - least }
            }
            val fits = pills.sum() + least * pills.lastIndex <= end - PageMargin.roundToPx()
            if (fits) least else (least..least * 2).firstOrNull(::cuts) ?: least
        }.toDp()
    }
}

/** What can be tapped around the pills reaches past the row. */
private fun Modifier.asHighAsPills(): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val reach = ((TouchTarget - PillHeight) / 2).roundToPx()
        val height = PillHeight.roundToPx()
        layout(placeable.width, height) { placeable.place(0, height + reach - placeable.height) }
    }

private fun Modifier.fadingStart(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val margin = PageMargin.toPx()
        val ltr = layoutDirection == LayoutDirection.Ltr
        val colors = listOf(Color.Transparent, Color.Black)
        val edge = Brush.horizontalGradient(colors, if (ltr) 0f else size.width, if (ltr) margin else size.width - margin)
        drawRect(edge, blendMode = BlendMode.DstIn)
    }

/** Moves the row no further than it takes to see all of one choice. */
private suspend fun LazyListState.showWhole(index: Int) {
    val shown = snapshotFlow { layoutInfo }.first { it.totalItemsCount > index && it.visibleItemsInfo.isNotEmpty() }
    val item = shown.visibleItemsInfo.firstOrNull { it.index == index } ?: return animateScrollToItem(index)
    val end = shown.viewportEndOffset - shown.afterContentPadding
    val by = minOf(item.offset, 0) + maxOf(item.offset + item.size - end, 0)
    if (by != 0) animateScrollBy(by.toFloat(), Motion.state())
}
