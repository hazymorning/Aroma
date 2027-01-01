package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

@Stable
class ListReorder internal constructor(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val onMove: (from: Any, to: Any) -> Unit,
    private val canMove: (from: Any, to: Any) -> Boolean,
) {
    var held: Any? by mutableStateOf(null)
        private set

    private var settling: Any? by mutableStateOf(null)
    private var top by mutableFloatStateOf(0f)
    private val settle = Animatable(0f)

    /** A row dragged past another stays past it, however fast the finger moves on. */
    private var last: LazyListItemInfo? = null

    internal var startEdge = 0f
    internal var endEdge = 0f
    internal var topSpeed = 0f

    fun lift(key: Any): Boolean {
        val row = row(key) ?: return false
        settling = null
        last = null
        held = key
        top = row.offset.toFloat()
        return true
    }

    fun drag(by: Float) {
        val key = held ?: return
        top += by
        moveIfPassed(key)
    }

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
        if (target.key == last?.key && target.index == last?.index) return
        last = target
        onMove(key, target.key)
    }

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

    fun shift(key: Any): Float =
        when (key) {
            held -> shiftOf(key)
            settling -> settle.value
            else -> 0f
        }

    fun isLifted(key: Any): Boolean = key == held || key == settling

    private fun shiftOf(key: Any): Float = row(key)?.let { top - it.offset } ?: 0f

    private fun row(key: Any): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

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
        return (over * SPEED_PER_PIXEL).coerceIn(-topSpeed, topSpeed)
    }

    internal fun afterScroll() = held?.let(::moveIfPassed)

    private companion object {
        const val SPEED_PER_PIXEL = 12f
    }
}

@Composable
fun rememberListReorder(
    list: LazyListState,
    onMove: (from: Any, to: Any) -> Unit,
    canMove: (from: Any, to: Any) -> Boolean = { _, _ -> true },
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
        reorder.topSpeed = TopSpeed.toPx()
    }
    LaunchedEffect(reorder) {
        snapshotFlow { reorder.edgeSpeed() != 0f }.collectLatest { atEdge ->
            if (!atEdge) return@collectLatest
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                list.scrollBy(reorder.edgeSpeed() * (now - last) / NANOS_PER_SECOND)
                reorder.afterScroll()
                last = now
            }
        }
    }
    return reorder
}

private val TopSpeed = 800.dp
private const val NANOS_PER_SECOND = 1_000_000_000f

@Composable
fun Modifier.dragToMove(
    reorder: ListReorder?,
    key: Any,
    afterHold: Boolean,
    onDrop: () -> Unit,
    onHold: () -> Unit = {},
): Modifier {
    val haptics = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    val mover by rememberUpdatedState(reorder)
    val drop by rememberUpdatedState(onDrop)
    val hold by rememberUpdatedState(onHold)
    return pointerInput(key, afterHold) {
        var moved = 0f
        val lift = { _: Offset ->
            moved = 0f
            mover?.lift(key)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
        val drag: (PointerInputChange, Offset) -> Unit = { change, amount ->
            change.consume()
            moved += abs(amount.x) + abs(amount.y)
            mover?.drag(amount.y)
        }
        val release = {
            mover?.drop()
            drop()
        }
        if (afterHold) {
            detectDragGesturesAfterLongPress(
                onDragStart = lift,
                onDrag = drag,
                onDragEnd = {
                    release()
                    if (moved < slop) hold()
                },
                onDragCancel = release,
            )
        } else {
            detectDragGestures(onDragStart = lift, onDragEnd = release, onDragCancel = release, onDrag = drag)
        }
    }
}

@Composable
fun DragHandle(reorder: ListReorder, key: Any, onDrop: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(TouchTarget).dragToMove(reorder, key, afterHold = false, onDrop), contentAlignment = Alignment.Center) {
        DecorativeIcon(R.drawable.ic_drag_handle, AromaTheme.colors.inkTertiary)
    }
}

@Composable
fun rememberMoves(index: Int, last: Int, onMove: (from: Int, to: Int) -> Unit): List<CustomAccessibilityAction> {
    val up = stringResource(R.string.action_move_up)
    val down = stringResource(R.string.action_move_down)
    val move by rememberUpdatedState(onMove)
    return remember(index, last, up, down) {
        listOfNotNull(
            CustomAccessibilityAction(up) { move(index, index - 1).let { true } }.takeIf { index > 0 },
            CustomAccessibilityAction(down) { move(index, index + 1).let { true } }.takeIf { index < last },
        )
    }
}

/** Alt or Ctrl with an arrow moves the row that has the focus by one place, and it stays in view. */
@Composable
fun Modifier.movedByKeys(index: Int, last: Int, onMove: (from: Int, to: Int) -> Unit): Modifier {
    val view = remember { BringIntoViewRequester() }
    var movedTo by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(index) {
        if (movedTo != index) return@LaunchedEffect
        movedTo = null
        withFrameNanos {}
        view.bringIntoView()
    }
    return bringIntoViewRequester(view).onKeyEvent { event ->
        val to =
            when (event.key) {
                Key.DirectionUp -> index - 1
                Key.DirectionDown -> index + 1
                else -> return@onKeyEvent false
            }
        if (!event.isAltPressed && !event.isCtrlPressed) return@onKeyEvent false
        if (event.type == KeyEventType.KeyDown && to in 0..last) {
            movedTo = to
            onMove(index, to)
        }
        true
    }
}

fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

@Composable
internal fun <T> ReorderSheet(
    title: String,
    hint: String,
    items: List<T>,
    key: (T) -> String,
    onOrder: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    onTap: ((T) -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(),
    empty: String? = null,
    last: (@Composable () -> Unit)? = null,
    row: @Composable (item: T, modifier: Modifier, handle: @Composable () -> Unit) -> Unit,
) {
    // Rows that were moved stay where they are until their new order is stored.
    var moved by remember { mutableStateOf<List<T>?>(null) }
    val order = moved ?: items
    val list = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val reorder =
        rememberListReorder(
            list = list,
            onMove = { from, to ->
                val now = moved ?: items
                moved = now.moved(now.indexOfFirst { key(it) == from }, now.indexOfFirst { key(it) == to })
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            },
            canMove = { _, to -> items.any { key(it) == to } },
        )
    LaunchedEffect(items) { if (reorder.held == null) moved = null }
    val keep: () -> Unit = { moved?.takeIf { it != items }?.let { onOrder(it.map(key)) } }
    val shape = AromaTheme.shapes.thumbnail
    val paper = AromaTheme.colors.sheet
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = title,
        meta = { Text(hint, style = AromaTheme.type.bodySmall) },
    ) { hideThen ->
        if (order.isEmpty() && empty != null) {
            SmallNote(empty)
        }
        LazyColumn(Modifier.weight(1f, fill = false).goneBelowHead(list::scrolledBeneath), list, contentPadding) {
            itemsIndexed(order, key = { _, item -> key(item) }) { index, item ->
                val id = key(item)
                val lifted = reorder.isLifted(id)
                val lift by animateFloatAsState(if (reorder.held == id) 1f else 0f, Motion.state(), label = "rowLift")
                val move = { from: Int, to: Int ->
                    moved = order.moved(from, to)
                    keep()
                }
                val moves = rememberMoves(index, order.lastIndex, move)
                val interaction = remember { MutableInteractionSource() }
                row(
                    item,
                    Modifier
                        .animateRow(this, glides = !lifted)
                        .zIndex(if (lifted) 1f else 0f)
                        .lineAbove(index > 0)
                        .graphicsLayer { translationY = reorder.shift(id) }
                        .semantics(mergeDescendants = true) { customActions = moves }
                        // So the signs in the handles end on the margin.
                        .padding(horizontal = PageMargin - Space.s20)
                        .layeredShadow(AromaTheme.shadows.menu, shape) { lift }
                        .clip(shape)
                        .drawBehind { drawRect(paper, alpha = lift) }
                        .dragToMove(reorder, id, afterHold = true, onDrop = keep)
                        .movedByKeys(index, order.lastIndex, move)
                        .then(
                            if (onTap != null) {
                                Modifier.clickable(interaction, PressTint, role = Role.Button) { onTap(item) }
                            } else {
                                Modifier.indication(interaction, PressTint).focusable(interactionSource = interaction)
                            },
                        ),
                ) { DragHandle(reorder, id, onDrop = keep) }
            }
            if (last != null) {
                item(key = "last") {
                    Column(Modifier.animateRow(this)) {
                        if (order.isNotEmpty()) Separator()
                        last()
                    }
                }
            }
        }
        SheetFooter(more = list::canScrollForward) {
            SheetButton(stringResource(R.string.action_done), onClick = { hideThen(onDismiss) })
        }
    }
}
