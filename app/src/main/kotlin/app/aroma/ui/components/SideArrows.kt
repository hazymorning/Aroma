package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import app.aroma.R
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.launch

/**
 * A [row] that scrolls sideways gets arrows at its ends while a mouse rests on it, since a mouse's wheel only
 * scrolls up and down. An arrow shows only where more of the row lies beyond, and turns it by most of its width.
 * The arrows stand [middle] below the row's top, such as halfway down its cards' photos.
 */
@Composable
fun SideArrows(state: LazyListState, middle: Dp, modifier: Modifier = Modifier, row: @Composable () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scope = rememberCoroutineScope()
    val turn = { by: Float -> scope.launch { state.animateScrollBy(by * state.layoutInfo.viewportSize.width * TURN) } }
    Box(modifier.hoverable(hover)) {
        row()
        Arrow(
            shown = hovered && state.canScrollBackward,
            icon = R.drawable.ic_chevron_left,
            label = stringResource(R.string.action_scroll_left),
            onClick = { turn(-1f) },
            modifier =
                Modifier
                    .align(Alignment.TopStart)
                    .padding(start = Space.s8, top = middle - TouchTarget / 2),
        )
        Arrow(
            shown = hovered && state.canScrollForward,
            icon = R.drawable.ic_chevron_right,
            label = stringResource(R.string.action_scroll_right),
            onClick = { turn(1f) },
            modifier =
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = Space.s8, top = middle - TouchTarget / 2),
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

/** Most of the row's width, so the card cut at its edge comes into full view. */
private const val TURN = 0.8f
