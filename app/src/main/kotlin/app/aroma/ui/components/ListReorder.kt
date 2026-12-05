package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Drag-to-reorder for lazy list rows. [canMove] limits where a row may go, e.g. within one aisle.
 * Holding a row past [startEdge] or [endEdge] auto-scrolls the list.
 */
@Stable
class ListReorder internal constructor(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val onMove: (from: Any, to: Any) -> Unit,
    private val canMove: (from: Any, to: Any) -> Boolean,
) {
    /** Key of the dragged row, or null. */
    var held: Any? by mutableStateOf(null)
        private set

    /** Key of the row animating into place after a drop. */
    private var settling: Any? by mutableStateOf(null)

    /** Dragged row's top in viewport coordinates. */
    private var top by mutableFloatStateOf(0f)
    private val settle = Animatable(0f)

    internal var startEdge = 0f
    internal var endEdge = 0f

    /** Starts dragging row [key]; false if it is not visible. */
    fun lift(key: Any): Boolean {
        val row = row(key) ?: return false
        settling = null
        held = key
        top = row.offset.toFloat()
        return true
    }

    /** Moves the dragged row [by] pixels. */
    fun drag(by: Float) {
        val key = held ?: return
        top += by
        moveIfPassed(key)
    }

    /** Swaps when the middles cross, so the row never flips back and forth over a taller one. */
    private fun moveIfPassed(key: Any) {
        val row = row(key) ?: return
        val laid = row.offset + row.size / 2f
        val dragged = top + row.size / 2f
        val passed =
            list.layoutInfo.visibleItemsInfo.filter { other ->
                val middle = other.offset + other.size / 2f
                other.key != key &&
                    (if (dragged > laid) middle > laid && middle <= dragged else middle < laid && middle >= dragged) &&
                    canMove(key, other.key)
            }
        val target = (if (dragged > laid) passed.maxByOrNull { it.offset } else passed.minByOrNull { it.offset }) ?: return
        onMove(key, target.key)
    }

    /** Releases the dragged row and animates it into its new place. */
    fun drop() {
        val key = held ?: return
        val from = shiftOf(key)
        held = null
        settling = key
        scope.launch {
            settle.snapTo(from)
            settle.animateTo(0f, Motion.state())
            if (settling == key) settling = null
        }
    }

    /** Draw offset of row [key] from its laid-out position; read it in the draw phase. */
    fun shift(key: Any): Float =
        when (key) {
            held -> shiftOf(key)
            settling -> settle.value
            else -> 0f
        }

    /** True while row [key] is dragged or settling, so it draws above the others. */
    fun isLifted(key: Any): Boolean = key == held || key == settling

    private fun shiftOf(key: Any): Float = row(key)?.let { top - it.offset } ?: 0f

    private fun row(key: Any): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

    /** Auto-scroll speed in px per frame while the dragged row is past an edge. */
    internal fun edgeSpeed(): Float {
        val key = held ?: return 0f
        val row = row(key) ?: return 0f
        val info = list.layoutInfo
        val start = info.viewportStartOffset + startEdge
        val end = info.viewportEndOffset - endEdge
        val over =
            when {
                top < start -> top - start
                top + row.size > end -> top + row.size - end
                else -> return 0f
            }
        return (over * EDGE_PACE).coerceIn(-MAX_SPEED, MAX_SPEED)
    }

    internal fun afterScroll() = held?.let(::moveIfPassed)

    private companion object {
        /** Fraction of the overshoot past the edge scrolled per frame. */
        const val EDGE_PACE = 0.2f
        const val MAX_SPEED = 40f
    }
}

/** [startEdge] and [endEdge]: list areas covered by bars, where a dragged row auto-scrolls. */
@Composable
fun rememberListReorder(
    list: LazyListState,
    onMove: (from: Any, to: Any) -> Unit,
    canMove: (from: Any, to: Any) -> Boolean,
    startEdge: Dp = 0.dp,
    endEdge: Dp = 0.dp,
): ListReorder {
    val scope = rememberCoroutineScope()
    val move by rememberUpdatedState(onMove)
    val may by rememberUpdatedState(canMove)
    val reorder = remember(list) { ListReorder(list, scope, { from, to -> move(from, to) }, { from, to -> may(from, to) }) }
    with(LocalDensity.current) {
        reorder.startEdge = startEdge.toPx()
        reorder.endEdge = endEdge.toPx()
    }
    // Loops per frame only while a row is held at an edge, so an idle list requests no frames.
    LaunchedEffect(reorder) {
        snapshotFlow { reorder.edgeSpeed() != 0f }.collectLatest { atEdge ->
            while (atEdge) {
                val speed = reorder.edgeSpeed()
                if (speed == 0f) break
                list.scrollBy(speed)
                reorder.afterScroll()
                withFrameNanos {}
            }
        }
    }
    return reorder
}
