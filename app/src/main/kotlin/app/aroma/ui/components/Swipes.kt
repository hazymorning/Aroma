package app.aroma.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

private enum class RowSwipe { Rest, Out }

@Composable
internal fun SwipeToRemove(onRemove: () -> Unit, content: @Composable () -> Unit) {
    val state = remember { AnchoredDraggableState(RowSwipe.Rest) }
    val haptics = LocalHapticFeedback.current
    val armed = state.targetValue == RowSwipe.Out
    LaunchedEffect(armed) {
        if (armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
    }
    val remove by rememberUpdatedState(onRemove)
    LaunchedEffect(state) {
        snapshotFlow { state.isGone() }.first { it }
        remove()
    }
    val glyph by animateFloatAsState(if (armed) 1f else 0.45f, tween(Motion.STATE), label = "removeGlyph")
    val threshold = with(LocalDensity.current) { RemoveThreshold.toPx() }
    Box {
        Box(
            Modifier
                .matchParentSize()
                // Behind a row that is held it would show in the round corners.
                .graphicsLayer { alpha = if (state.offset < 0f) 1f else 0f }
                .background(AromaTheme.colors.error.copy(alpha = 0.08f))
                .padding(end = PageMargin),
            contentAlignment = Alignment.CenterEnd,
        ) {
            DecorativeIcon(
                R.drawable.ic_delete,
                AromaTheme.colors.error,
                Modifier.graphicsLayer { alpha = glyph },
            )
        }
        Box(
            Modifier
                .anchoredDraggable(
                    state = state,
                    reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                    orientation = Orientation.Horizontal,
                    flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, { threshold }, Motion.LetGo),
                ).layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    state.updateAnchors(
                        DraggableAnchors {
                            RowSwipe.Rest at 0f
                            RowSwipe.Out at -placeable.width.toFloat()
                        },
                    )
                    layout(placeable.width, placeable.height) { placeable.placeRelative(state.requireOffset().roundToInt(), 0) }
                }.graphicsLayer { alpha = if (state.isGone()) 0f else 1f },
        ) { content() }
    }
}

private val RemoveThreshold = 56.dp

private fun AnchoredDraggableState<RowSwipe>.isGone(): Boolean = offset <= anchors.positionOf(RowSwipe.Out) * GONE

private const val GONE = 0.95f
