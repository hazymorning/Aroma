package app.aroma.feature.shopping

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.model.ShoppingGroups
import app.aroma.core.model.ShoppingItem
import app.aroma.ui.components.AisleHead
import app.aroma.ui.components.CheckSize
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.HairLine
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.ListPicture
import app.aroma.ui.components.ListReorder
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.SwipeToRemove
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.dragToMove
import app.aroma.ui.components.lineAbove
import app.aroma.ui.components.moved
import app.aroma.ui.components.movedByKeys
import app.aroma.ui.components.onRightClick
import app.aroma.ui.components.rememberListReorder
import app.aroma.ui.components.rememberMoves
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

@Composable
internal fun ItemList(
    state: ShoppingUiState,
    actions: ShoppingActions,
    list: LazyListState,
    foot: Dp,
    onEdit: (ShoppingItem) -> Unit,
    header: @Composable () -> Unit,
) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val order = rememberItemOrder(state, list, foot, actions.onReorder)
    val (sections, checked) = order.groups
    // One group of things without an aisle is simply the list.
    val aisled = sections.size > 1 || sections.any { it.aisle != null }
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = foot + EndSpace),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") { header() }
        if (!aisled) item(key = "headGap") { Spacer(Modifier.height(Space.s16)) }
        if (state.isLoading) {
            item(key = "loading") { Loading(Modifier.skeletonRow(this).widthIn(max = ListWidth)) }
        } else if (sections.isEmpty()) {
            item(key = "empty") {
                NothingOpen(state, actions.onAddFromPlan, Modifier.animateRow(this).clearOfBars().widthIn(max = ListWidth))
            }
        }
        sections.forEach { section ->
            item(key = "label-${section.aisle?.id}", contentType = "label") {
                val row = Modifier.animateRow(this).background(AromaTheme.colors.background)
                if (aisled) {
                    AisleHead(section.aisle?.name ?: stringResource(R.string.shopping_other), row)
                } else {
                    Spacer(row.fillMaxWidth().height(HairLine))
                }
            }
            itemRows(section.items, actions, foot, onEdit, order)
        }
        if (checked.isNotEmpty()) {
            item(key = "done", contentType = "done") {
                DoneHead(
                    count = checked.size,
                    open = showDone,
                    onToggle = { showDone = !showDone },
                    onClear = actions.onClearChecked,
                    modifier =
                        Modifier
                            .animateRow(this)
                            .clearOfBars(foot = foot)
                            .fillMaxWidth()
                            .background(AromaTheme.colors.background)
                            .padding(top = if (sections.isEmpty()) Space.s32 else Space.s12),
                )
            }
            if (showDone) itemRows(checked, actions, foot, onEdit, order = null)
        }
    }
}

@Composable
private fun NothingOpen(state: ShoppingUiState, onAddFromPlan: () -> Unit, modifier: Modifier = Modifier) {
    val planned = state.plannedRecipes > 0
    if (state.groups.checked.isNotEmpty()) {
        EmptyPage(stringResource(R.string.shopping_done_title), modifier, picture = { ListPicture(done = true) })
    } else {
        EmptyPage(
            title = stringResource(R.string.shopping_empty_title),
            text = stringResource(if (planned) R.string.shopping_planned else R.string.shopping_empty_hint),
            picture = { ListPicture() },
            actionLabel = stringResource(R.string.shopping_add_from_plan).takeIf { planned },
            onAction = onAddFromPlan,
            modifier = modifier,
        )
    }
}

private class ItemOrder(val groups: ShoppingGroups, val reorder: ListReorder, val onDrop: () -> Unit)

/** Items only move within their aisle. */
@Composable
private fun rememberItemOrder(state: ShoppingUiState, list: LazyListState, foot: Dp, onReorder: (List<String>) -> Unit): ItemOrder {
    var dragged by remember { mutableStateOf(emptyList<String>()) }
    val groups = remember(state.groups, dragged) { state.groups.inOrder(dragged) }
    val haptics = LocalHapticFeedback.current
    val reorder =
        rememberListReorder(
            list = list,
            onMove = { from, to ->
                val aisle = groups.aisleWith(from)
                dragged = aisle.moved(aisle.indexOf(from), aisle.indexOf(to))
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            },
            canMove = { from, to -> to in groups.aisleWith(from) },
            startEdge = topBarInset(),
            endEdge = foot,
        )
    LaunchedEffect(state.list) { if (reorder.held == null) dragged = emptyList() }
    return ItemOrder(groups, reorder, onDrop = { if (dragged.isNotEmpty()) onReorder(dragged) })
}

private fun ShoppingGroups.aisleWith(item: Any): List<String> =
    sections.map { section -> section.items.map { it.id } }.firstOrNull { item in it }.orEmpty()

private fun ShoppingGroups.inOrder(ids: List<String>): ShoppingGroups {
    val places = ids.withIndex().associate { (place, id) -> id to place }
    return copy(sections = sections.map { section -> section.copy(items = section.items.sortedBy { places[it.id] ?: ids.size }) })
}

/** Held, an open item can be dragged to another place in the [order]. Any item let go where it was opens for editing. */
private fun LazyListScope.itemRows(
    items: List<ShoppingItem>,
    actions: ShoppingActions,
    foot: Dp,
    onEdit: (ShoppingItem) -> Unit,
    order: ItemOrder?,
) {
    fun key(item: ShoppingItem) = if (order == null) "done-${item.id}" else item.id
    val onDrop = order?.onDrop ?: {}
    itemsIndexed(items, key = { _, item -> key(item) }, contentType = { _, _ -> "item" }) { index, item ->
        val row = key(item)
        val reorder = order?.reorder
        val lifted = reorder?.isLifted(row) == true
        val lift by animateFloatAsState(if (reorder?.held == row) 1f else 0f, Motion.state(), label = "rowLift")
        val move = { from: Int, to: Int -> actions.onReorder(items.map { it.id }.moved(from, to)) }
        val moves = if (order != null) rememberMoves(index, items.lastIndex, move) else emptyList()
        val floating = if (lifted) Modifier.layeredShadow(AromaTheme.shadows.menu, AromaTheme.shapes.field) { lift } else Modifier
        val edit = { onEdit(item) }
        val delete = { actions.onDelete(item) }
        Box(
            Modifier
                .animateRow(this, glides = !lifted)
                .clearOfBars(foot = foot)
                .zIndex(if (lifted) 1f else 0f)
                .fillMaxWidth(),
        ) {
            Box(Modifier.widthIn(max = ListWidth).graphicsLayer { translationY = reorder?.shift(row) ?: 0f }.then(floating)) {
                SwipeToRemove(onRemove = delete) {
                    ItemRow(
                        item = item,
                        onToggle = { actions.onToggle(item) },
                        talkBack = talkBackActions(item, actions, onEdit, moves),
                        modifier =
                            Modifier
                                .clip(if (lifted) AromaTheme.shapes.field else RectangleShape)
                                .background(lerp(AromaTheme.colors.background, AromaTheme.colors.sheet, lift))
                                .lineAbove(index > 0 && !lifted, start = ItemSize.Regular.words)
                                .then(if (order != null) Modifier.movedByKeys(index, items.lastIndex, move) else Modifier)
                                .editedByKeys(edit, delete)
                                .onRightClick { edit() }
                                .dragToMove(reorder, row, afterHold = true, onDrop, onHold = edit),
                    )
                }
            }
        }
    }
}

private fun Modifier.editedByKeys(onEdit: () -> Unit, onDelete: () -> Unit): Modifier =
    onKeyEvent { event ->
        val action =
            when (event.key) {
                Key.F2 -> onEdit
                Key.Delete -> onDelete
                else -> return@onKeyEvent false
            }
        if (event.type == KeyEventType.KeyDown) action()
        true
    }

@Composable
private fun talkBackActions(
    item: ShoppingItem,
    actions: ShoppingActions,
    onEdit: (ShoppingItem) -> Unit,
    moves: List<CustomAccessibilityAction>,
): List<CustomAccessibilityAction> {
    val edit = CustomAccessibilityAction(stringResource(R.string.shopping_edit_item)) { onEdit(item).let { true } }
    val delete = CustomAccessibilityAction(stringResource(R.string.action_delete)) { actions.onDelete(item).let { true } }
    return listOf(edit) + moves + delete
}

/** One row for all that is done. A tap unfolds it. */
@Composable
private fun DoneHead(
    count: Int,
    open: Boolean,
    onToggle: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val turn by animateFloatAsState(if (open) HALF_TURN else 0f, Motion.state(), label = "doneChevron")
    val soft = AromaTheme.colors.inkSecondary
    Row(
        modifier
            .wrapContentWidth(Alignment.Start)
            .widthIn(max = ListWidth)
            .fillMaxWidth()
            .padding(end = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .clickable(role = Role.Button, onClick = onToggle)
                .heightIn(min = RowHeight.oneLine)
                .padding(start = PageMargin)
                .semantics { heading() },
            horizontalArrangement = Arrangement.spacedBy(ItemSize.Regular.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(CheckSize), contentAlignment = Alignment.Center) {
                DecorativeIcon(R.drawable.ic_expand_more, soft, Modifier.rotate(turn))
            }
            RollingText(stringResource(R.string.shopping_done_group, count), style = AromaTheme.type.label, color = soft)
        }
        TextAction(stringResource(R.string.action_clear), onClear)
    }
}

private const val HALF_TURN = 180f

@Composable
private fun Loading(modifier: Modifier = Modifier) {
    Column(modifier) {
        LineWidths.forEachIndexed { index, width ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .lineAbove(index > 0, start = ItemSize.Regular.words)
                    .height(ItemSize.Regular.minHeight)
                    .padding(start = PageMargin),
                horizontalArrangement = Arrangement.spacedBy(ItemSize.Regular.gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Skeleton(Modifier.size(CheckSize), shape = CircleShape)
                SkeletonLine(Modifier.width(width))
            }
        }
    }
}

private val LineWidths = listOf(176.dp, 128.dp, 216.dp, 152.dp, 192.dp)
