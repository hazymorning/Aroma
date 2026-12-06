package app.aroma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import app.aroma.ui.theme.Motion

/**
 * Needs stable keys; a removed row fades late so a multi-row box closes without a gap.
 * Set [glides] false while a row is dragged so it stays under the finger.
 */
fun Modifier.animateRow(scope: LazyItemScope, glides: Boolean = true): Modifier =
    with(scope) {
        animateItem(
            fadeInSpec = tween(Motion.STATE, easing = Motion.Decelerate),
            placementSpec = if (glides) tween(Motion.STATE, easing = Motion.Decelerate) else null,
            fadeOutSpec = tween(Motion.EDGE, delayMillis = Motion.EDGE),
        )
    }

/** For rows without a background: old rows fade out before new ones fade in, so none show through. */
fun Modifier.animateOpenRow(scope: LazyItemScope): Modifier =
    with(scope) {
        animateItem(
            fadeInSpec = Motion.after(),
            placementSpec = tween(Motion.STATE, easing = Motion.Decelerate),
            fadeOutSpec = Motion.edge(),
        )
    }

/**
 * Column that animates rows added or removed by [key], like a lazy list; initial rows don't animate.
 * Leaving rows ignore taps, focus and TalkBack, since their data is gone.
 */
@Composable
fun <T> RowsInMotion(items: List<T>, key: (T) -> Any, modifier: Modifier = Modifier, row: @Composable (T) -> Unit) {
    val rows = remember { ShownRows<T>() }.update(items, key)
    Column(modifier) {
        rows.forEach { shown ->
            key(shown.key) {
                AnimatedVisibility(visibleState = shown.visible, enter = RoomOpens, exit = RoomCloses) {
                    Box(if (shown.visible.targetState) Modifier else Leaving) { row(shown.item) }
                }
            }
        }
    }
}

private val Leaving =
    Modifier
        .clearAndSetSemantics {}
        .focusProperties { canFocus = false }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        }

/** Enter transition for rows outside a lazy list. */
val RoomOpens: EnterTransition = expandVertically(Motion.state(), expandFrom = Alignment.Top) + fadeIn(Motion.state())

/** Fades out in place before the space closes. */
val RoomCloses: ExitTransition =
    fadeOut(Motion.edge()) + shrinkVertically(tween(Motion.STATE, delayMillis = Motion.EDGE / 2, easing = Motion.Decelerate), Alignment.Top)

private class ShownRow<T>(val key: Any, item: T, val visible: MutableTransitionState<Boolean>) {
    var item by mutableStateOf(item)
}

/** Keeps leaving rows in their old position until they finish animating out. */
private class ShownRows<T> {
    private var rows: List<ShownRow<T>> = emptyList()
    private var last: List<T>? = null

    fun update(items: List<T>, key: (T) -> Any): List<ShownRow<T>> {
        if (items === last) return rows
        val first = last == null
        last = items
        val known = rows.associateBy { it.key }
        val next =
            items
                .map { item ->
                    val id = key(item)
                    val row = known[id] ?: ShownRow(id, item, MutableTransitionState(first))
                    row.item = item
                    row.visible.targetState = true
                    row
                }.toMutableList()
        // A removed row stays after the row it followed until its exit finishes.
        var after: ShownRow<T>? = null
        for (row in rows) {
            if (next.any { it === row }) {
                after = row
                continue
            }
            if (row.visible.isIdle && !row.visible.currentState) continue
            row.visible.targetState = false
            next.add(after?.let { previous -> next.indexOfFirst { it === previous } + 1 } ?: 0, row)
            after = row
        }
        rows = next
        return next
    }
}
