package app.aroma.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.unit.IntOffset
import app.aroma.ui.theme.Motion

/** Whether the page is still coming in. What it has read by then is there with it, as a second fade would look like a flicker. */
internal val LocalPageComes = compositionLocalOf { false }

@Composable
fun Modifier.animateRow(scope: LazyItemScope, glides: Boolean = true): Modifier =
    movesIn(scope, Motion.state(), if (glides) Motion.state() else null, tween(Motion.EDGE, delayMillis = Motion.EDGE))

@Composable
fun Modifier.animateOpenRow(scope: LazyItemScope, glides: Boolean = true): Modifier =
    movesIn(scope, Motion.after(), if (glides) Motion.state() else null, Motion.edge())

@Composable
private fun Modifier.movesIn(
    scope: LazyItemScope,
    comes: FiniteAnimationSpec<Float>,
    glides: FiniteAnimationSpec<IntOffset>?,
    goes: FiniteAnimationSpec<Float>,
): Modifier {
    val still = LocalPageComes.current
    return with(scope) { animateItem(comes.takeUnless { still }, glides.takeUnless { still }, goes.takeUnless { still }) }
}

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

internal val Unfold: EnterTransition = expandVertically(Motion.state()) + fadeIn(Motion.state())
internal val Fold: ExitTransition = shrinkVertically(Motion.state()) + fadeOut(Motion.state())

val RoomOpens: EnterTransition = expandVertically(Motion.state(), expandFrom = Alignment.Top) + fadeIn(Motion.state())
val RoomCloses: ExitTransition = fadeOut(Motion.edge()) + shrinkVertically(Motion.state(delayMillis = Motion.EDGE / 2), Alignment.Top)

private class ShownRow<T>(val key: Any, item: T, val visible: MutableTransitionState<Boolean>) {
    var item by mutableStateOf(item)
}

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

internal fun atOnce(): ContentTransform =
    ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = SizeTransform(clip = false) { _, _ -> snap() })

fun fadeThrough(): ContentTransform =
    ContentTransform(fadeIn(Motion.after()), fadeOut(Motion.edge()), sizeTransform = SizeTransform(clip = false) { _, _ -> Motion.state() })
