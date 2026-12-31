package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The names of the cards have two lines at most, or three in large letters. Otherwise a long one further on would leave a gap here. */
@Composable
internal fun <T> CardCarousel(
    items: List<T>,
    key: (T) -> String,
    name: (T) -> String,
    inset: Dp = PageMargin,
    state: LazyListState = rememberLazyListState(),
    leastLines: Int = MIN_TITLE_LINES,
    card: @Composable (item: T, titleLines: Int, modifier: Modifier) -> Unit,
) {
    BoxWithConstraints {
        val width = cardWidth(maxWidth - inset)
        val most = if (LocalDensity.current.fontScale > LARGE_LETTERS) 3 else 2
        val titleLines = rememberTitleLines(items.map(name), width, leastLines).coerceAtMost(most)
        Carousel(state, inset, gap = GridColumnGap, middle = width / cardPhoto / 2) {
            items(items, key = key) { card(it, titleLines, Modifier.width(width)) }
        }
    }
}

/** So wide that part of one more card always shows at the edge, which says that the row goes on. */
private fun cardWidth(room: Dp): Dp {
    val whole = ((room - NextCard) / (CardWidth + GridColumnGap)).roundToInt().coerceAtLeast(2)
    return maxOf((room - NextCard) / whole - GridColumnGap, LeastCardWidth)
}

private const val LARGE_LETTERS = 1.1f
private val CardWidth = 160.dp
private val LeastCardWidth = 140.dp
private val NextCard = 40.dp

/** A row that goes on past the edge. The arrows for a mouse stand at the [middle] of its pictures. */
@Composable
internal fun Carousel(
    state: LazyListState,
    inset: Dp,
    gap: Dp,
    middle: Dp,
    content: LazyListScope.() -> Unit,
) = TurnedByMouse(state, { by -> state.animateScrollBy(by * state.layoutInfo.viewportSize.width * TURN) }, middle = middle) {
    LazyRow(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = inset),
        horizontalArrangement = Arrangement.spacedBy(gap),
        content = content,
    )
}

/** What scrolls sideways has an arrow at each end while a mouse points at it, halfway down or at the [middle] of its pictures. */
@Composable
internal fun TurnedByMouse(
    state: ScrollableState,
    turn: suspend (by: Int) -> Unit,
    modifier: Modifier = Modifier,
    middle: Dp? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scope = rememberCoroutineScope()
    val top = middle?.let { it - TouchTarget / 2 } ?: 0.dp
    val (start, end) = if (middle != null) Alignment.TopStart to Alignment.TopEnd else Alignment.CenterStart to Alignment.CenterEnd
    Box(modifier.hoverable(hover)) {
        content()
        Arrow(
            shown = hovered && state.canScrollBackward,
            icon = R.drawable.ic_chevron_left,
            label = stringResource(R.string.action_scroll_left),
            onClick = { scope.launch { turn(-1) } },
            modifier = Modifier.align(start).padding(start = Space.s8, top = top),
        )
        Arrow(
            shown = hovered && state.canScrollForward,
            icon = R.drawable.ic_chevron_right,
            label = stringResource(R.string.action_scroll_right),
            onClick = { scope.launch { turn(1) } },
            modifier = Modifier.align(end).padding(end = Space.s8, top = top),
        )
    }
}

@Composable
private fun Arrow(
    shown: Boolean,
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(shown, modifier = modifier, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        IconButton(icon, label, onClick, place = IconButtonPlace.Photo)
    }
}

private const val TURN = 0.8f
