package app.aroma.feature.shopping

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.model.ShoppingGroups
import app.aroma.core.model.ShoppingItem
import app.aroma.ui.components.BoxPart
import app.aroma.ui.components.CheckSize
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.ListReorder
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.SwipeToRemove
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TonalBoxPart
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.dragToMove
import app.aroma.ui.components.liftedShape
import app.aroma.ui.components.moved
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberListReorder
import app.aroma.ui.components.rememberMoves
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.layeredShadow

@Composable
internal fun ItemList(
    state: ShoppingUiState,
    actions: ShoppingActions,
    list: LazyListState,
    newItem: NewItemState,
    onEdit: (ShoppingItem) -> Unit,
    header: @Composable () -> Unit,
) {
    var showDone by rememberSaveable { mutableStateOf(false) }
    val order = rememberItemOrder(state, list, actions.onReorder)
    val (sections, checked) = order.groups
    val bar = LocalBottomBarInset.current
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = bar + EndSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets(bottom = bar))),
    ) {
        item(key = "header") { header() }
        if (!state.isLoading && (state.list?.items.isNullOrEmpty() || newItem.isOpen)) {
            item(key = "add") { NewItemField(newItem, actions.onAddItem, Modifier.animateRow(this).pageColumn()) }
        }
        item(key = "headGap") { Spacer(Modifier.animateRow(this).height(HeaderGap)) }
        if (state.isLoading) {
            item(key = "loading") { Loading(Modifier.skeletonRow(this).pageColumn()) }
        } else if (sections.isEmpty()) {
            item(key = "empty") { NothingOpen(state, actions.onAddFromPlan, Modifier.animateRow(this).paperGround()) }
        }
        sections.forEachIndexed { index, section ->
            item(key = "label-${section.aisle?.id}", contentType = "label") {
                GroupHead(
                    text = section.aisle?.name ?: stringResource(R.string.shopping_other),
                    modifier =
                        Modifier
                            .animateRow(this)
                            .paperGround()
                            .padding(start = PageMargin, end = PageMargin, top = if (index == 0) 0.dp else Space.s24, bottom = Space.s12),
                )
            }
            itemRows(section.items, actions, onEdit, order)
        }
        if (checked.isNotEmpty()) {
            item(key = "done", contentType = "done") {
                DoneHead(
                    count = checked.size,
                    open = showDone,
                    onToggle = { showDone = !showDone },
                    onClear = actions.onClearChecked,
                    modifier = Modifier.animateRow(this).paperGround(),
                )
            }
            if (showDone) itemRows(checked, actions, onEdit, order = null)
        }
    }
}

@Composable
private fun NothingOpen(state: ShoppingUiState, onAddFromPlan: () -> Unit, modifier: Modifier = Modifier) {
    if (state.groups.checked.isEmpty() && state.plannedRecipes > 0) {
        EmptyState(
            text = stringResource(R.string.shopping_planned),
            actionLabel = stringResource(R.string.shopping_add_from_plan),
            onAction = onAddFromPlan,
            modifier = modifier,
        )
    } else {
        val text = if (state.groups.checked.isEmpty()) R.string.shopping_empty_hint else R.string.shopping_done_title
        EmptyState(stringResource(text), modifier)
    }
}

@Composable
@ReadOnlyComposable
private fun Modifier.paperGround(): Modifier = pageColumn().background(AromaTheme.colors.background)

private class ItemOrder(val groups: ShoppingGroups, val reorder: ListReorder, val onDrop: () -> Unit)

/** Items only move within their aisle. */
@Composable
private fun rememberItemOrder(state: ShoppingUiState, list: LazyListState, onReorder: (List<String>) -> Unit): ItemOrder {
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
            startEdge = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight,
            endEdge = LocalBottomBarInset.current,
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
    onEdit: (ShoppingItem) -> Unit,
    order: ItemOrder?,
) {
    fun key(item: ShoppingItem) = if (order == null) "done-${item.id}" else item.id
    itemsIndexed(items, key = { _, item -> key(item) }, contentType = { _, _ -> "item" }) { index, item ->
        val row = key(item)
        val reorder = order?.reorder
        val lifted = reorder?.isLifted(row) == true
        val lift by animateFloatAsState(if (reorder?.held == row) 1f else 0f, Motion.state(), label = "rowLift")
        val part = BoxPart.of(index, items.size)
        TonalBoxPart(
            part = part,
            clip = !lifted,
            modifier =
                Modifier
                    .animateRow(this, glides = !lifted)
                    .zIndex(if (lifted) 1f else 0f)
                    .pageColumn()
                    .padding(horizontal = PageMargin),
        ) {
            if (index > 0) {
                val besideGap = reorder?.held == row || reorder?.held == key(items[index - 1])
                Separator(Modifier.alpha(if (besideGap) 0f else 1f), start = ItemSize.Regular.textEdge)
            }
            val floating =
                if (lifted) {
                    Modifier.layeredShadow(AromaTheme.shadows.menu, AromaTheme.shapes.box) { lift }.clip(part.liftedShape(lift))
                } else {
                    Modifier
                }
            Box(Modifier.graphicsLayer { translationY = reorder?.shift(row) ?: 0f }.then(floating)) {
                SwipeToRemove(onRemove = { actions.onDelete(item) }) {
                    ItemRow(
                        item = item,
                        onToggle = { actions.onToggle(item) },
                        talkBack = talkBackActions(items, index, actions, onEdit, movable = order != null),
                        modifier =
                            Modifier
                                .background(lerp(AromaTheme.colors.surface, AromaTheme.colors.surfaceInBox, lift))
                                .dragToMove(reorder, row, afterHold = true, order?.onDrop ?: {}, onHold = { onEdit(item) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun talkBackActions(
    items: List<ShoppingItem>,
    index: Int,
    actions: ShoppingActions,
    onEdit: (ShoppingItem) -> Unit,
    movable: Boolean,
): List<CustomAccessibilityAction> {
    val item = items[index]
    val edit = CustomAccessibilityAction(stringResource(R.string.shopping_edit_item)) { onEdit(item).let { true } }
    val delete = CustomAccessibilityAction(stringResource(R.string.action_delete)) { actions.onDelete(item).let { true } }
    if (!movable) return listOf(edit, delete)
    val moves = rememberMoves(index, items.lastIndex) { from, to -> actions.onReorder(items.map { it.id }.moved(from, to)) }
    return listOf(edit) + moves + delete
}

/** "Done (3)" opens and folds the checked items. The way to clear them shows only while they are open. */
@Composable
private fun DoneHead(
    count: Int,
    open: Boolean,
    onToggle: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val turn by animateFloatAsState(if (open) HALF_TURN else 0f, Motion.state(), label = "doneChevron")
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = if (open) Space.s12 else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = TouchTarget)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RollingText(
                stringResource(R.string.shopping_done_group, count),
                style = AromaTheme.type.label,
                color = AromaTheme.colors.inkSecondary,
            )
            Spacer(Modifier.width(Space.s4))
            DecorativeIcon(R.drawable.ic_expand_more, AromaTheme.colors.inkSecondary, Modifier.rotate(turn))
        }
        AnimatedVisibility(visible = open, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            TextAction(stringResource(R.string.action_clear), onClear)
        }
    }
}

private const val HALF_TURN = 180f

@Composable
private fun Loading(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin)) {
        SkeletonLine(Modifier.width(HeadWidth))
        Spacer(Modifier.height(Space.s12))
        TonalBox {
            LineWidths.forEachIndexed { index, width ->
                Row(
                    Modifier.padding(top = if (index == 0) 0.dp else Space.s24),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Skeleton(Modifier.size(CheckSize), shape = CircleShape)
                    Spacer(Modifier.width(Space.s12))
                    SkeletonLine(Modifier.width(width))
                }
            }
        }
    }
}

private val HeadWidth = 96.dp
private val LineWidths = listOf(176.dp, 128.dp, 216.dp, 152.dp, 192.dp)
