package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import app.aroma.R
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.launch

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
    val titleLines = rememberTitleLines(items.map(name), CarouselCardWidth, leastLines)
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scope = rememberCoroutineScope()
    val turn = { by: Float -> scope.launch { state.animateScrollBy(by * state.layoutInfo.viewportSize.width * TURN) } }
    Box(Modifier.hoverable(hover)) {
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            items(items, key = key) { card(it, titleLines, Modifier.width(CarouselCardWidth)) }
        }
        Arrow(
            shown = hovered && state.canScrollBackward,
            icon = R.drawable.ic_chevron_left,
            label = stringResource(R.string.action_scroll_left),
            onClick = { turn(-1f) },
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = Space.s8, top = CarouselPhotoMiddle - TouchTarget / 2),
        )
        Arrow(
            shown = hovered && state.canScrollForward,
            icon = R.drawable.ic_chevron_right,
            label = stringResource(R.string.action_scroll_right),
            onClick = { turn(1f) },
            modifier = Modifier.align(Alignment.TopEnd).padding(end = Space.s8, top = CarouselPhotoMiddle - TouchTarget / 2),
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
