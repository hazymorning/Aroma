package app.aroma.feature.shopping

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.AromaMenuItem
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.CheckSize
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.ListReorder
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PillField
import app.aroma.ui.components.RaiseTabBarOver
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.ScrollToTopOnReselect
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberListReorder
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Radius
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space
import kotlinx.coroutines.flow.first

data class ShoppingUiState(
    val lists: List<ShoppingListInfo> = emptyList(),
    val list: ShoppingList? = null,
    val newItem: String = "",
    val isLoading: Boolean = true,
    /** Checks shown before the list has them, by item id. */
    val settlingChecks: Map<String, Boolean> = emptyMap(),
    /** Recipes planned for the coming days, whose ingredients the empty list offers to add. */
    val plannedRecipes: Int = 0,
    /** Unchecked items by list id, for the lists beside the one shown. */
    val openCounts: Map<String, Int> = emptyMap(),
) {
    fun isChecked(item: ShoppingItem): Boolean = settlingChecks[item.id] ?: item.checked
}

data class ShoppingActions(
    val onNewItemChange: (String) -> Unit = {},
    val onAddItem: () -> Unit = {},
    val onToggle: (ShoppingItem) -> Unit = {},
    val onDelete: (ShoppingItem) -> Unit = {},
    /** Text is null when unchanged; a null aisle means none. */
    val onEditItem: (ShoppingItem, String?, Aisle?) -> Unit = { _, _, _ -> },
    /** One aisle's open item ids in their new order. */
    val onReorder: (List<String>) -> Unit = {},
    /** Aisle ids in store order. */
    val onOrderAisles: (List<String>) -> Unit = {},
    val onCreateAisle: (String) -> Unit = {},
    val onRenameAisle: (Aisle, String) -> Unit = { _, _ -> },
    val onDeleteAisle: (Aisle) -> Unit = {},
    val onCheckAll: () -> Unit = {},
    val onPutAllBack: () -> Unit = {},
    val onClearChecked: () -> Unit = {},
    /** Receives the list as plain text. */
    val onShare: (String) -> Unit = {},
    /** Opens shopping mode for the list shown. */
    val onShop: () -> Unit = {},
    val onSelectList: (String) -> Unit = {},
    val onCreateList: (String) -> Unit = {},
    val onRenameList: (String) -> Unit = {},
    val onDeleteList: () -> Unit = {},
    val onAddFromPlan: () -> Unit = {},
)

private enum class ShoppingDialog { Create, Rename, Delete, Lists, Aisles }

/**
 * Open items boxed by aisle, checked ones folded under "Done"; holding an item drags it within its aisle.
 * [focusAdd] opens the add field with the keyboard up.
 */
@Composable
fun ShoppingScreen(
    state: ShoppingUiState,
    actions: ShoppingActions,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    focusAdd: Boolean = false,
    onFocusAddConsume: () -> Unit = {},
) {
    var dialog by rememberSaveable { mutableStateOf<ShoppingDialog?>(null) }
    // By id, so the sheet survives rotation and closes once its item is gone.
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    // Fresh scroll state per list, so another list starts at its top.
    val listState = key(state.list?.id) { rememberLazyListState() }
    ScrollToTopOnReselect(listState)
    RaiseTabBarOver(listState)
    val header = rememberHeaderState()
    val addFocus = remember { FocusRequester() }
    val current by rememberUpdatedState(state)
    val consumeFocusAdd by rememberUpdatedState(onFocusAddConsume)
    LaunchedEffect(focusAdd) {
        if (focusAdd) {
            adding = true
            // The field is a list item, so wait for the page before scrolling and focusing.
            snapshotFlow { current.isLoading }.first { !it }
            listState.scrollToItem(0)
            addFocus.requestWhenAttached()
            // Last, since consuming changes the key and would cancel this effect.
            consumeFocusAdd()
        }
    }
    LaunchedEffect(adding) {
        if (adding) addFocus.requestWhenAttached()
    }
    // Item order during a drag, shown until the list has saved it.
    var dragged by remember { mutableStateOf<List<String>?>(null) }
    // Grouped here, since the LazyColumn builder reruns on every keystroke in the add field.
    val groups = remember(state.list, dragged) { state.list?.grouped()?.inOrder(dragged) }
    val haptics = LocalHapticFeedback.current
    val barInset = LocalBottomBarInset.current
    val reorder =
        rememberListReorder(
            list = listState,
            onMove = { from, to ->
                val section = groups?.sections?.firstOrNull { section -> section.items.any { rowKey(it) == from } }
                if (section != null) {
                    val ids = section.items.map { it.id }
                    val moved = ids.moved(ids.indexOf((from as String).removePrefix(OPEN)), ids.indexOf((to as String).removePrefix(OPEN)))
                    dragged = moved
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
            },
            canMove = { from, to -> groups?.sameAisle(from, to) == true },
            startEdge = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight,
            endEdge = barInset,
        )
    // Drops the drag order once the list changes, unless a row is still held.
    LaunchedEffect(state.list) { if (reorder.held == null) dragged = null }
    val onDrop = {
        val order = dragged
        val before =
            order?.let { ids ->
                state.list
                    ?.grouped()
                    ?.sections
                    ?.firstOrNull { s -> s.items.any { it.id == ids.first() } }
            }
        if (order != null && before != null && before.items.map { it.id } != order) actions.onReorder(order)
    }
    // From 840 dp, with the height for it, the lists stand beside the one shown, which then gives the title its name.
    val besideLists = LocalWindowLayout.current.listBesideDetail
    val title = state.list?.name?.takeIf { besideLists } ?: stringResource(R.string.nav_shopping)
    val open = groups?.sections?.sumOf { it.items.size } ?: 0
    val locale = currentLocale()
    val other = stringResource(R.string.shopping_other)
    val headActions: @Composable () -> Unit = {
        val list = state.list
        if (list != null) {
            // Shopping mode waits for something to shop, and "+" for a list that has items: an empty one keeps its field open.
            if (groups?.sections?.isNotEmpty() == true) {
                IconButton(
                    R.drawable.ic_cart,
                    stringResource(R.string.shopping_mode_on),
                    onClick = actions.onShop,
                    place = IconButtonPlace.Header,
                )
            }
            if (list.items.isNotEmpty()) {
                IconButton(
                    R.drawable.ic_add,
                    stringResource(R.string.shopping_add_hint),
                    onClick = { adding = !adding },
                    place = IconButtonPlace.Header,
                )
            }
            ListMenu(
                choices =
                    MenuChoices(
                        // Beside the lists, switching and starting one happen there.
                        canSwitch = !besideLists && state.lists.size > 1,
                        canCreate = !besideLists,
                        canCheckAll = groups?.sections?.isNotEmpty() == true,
                        canPutBack = groups?.checked?.isNotEmpty() == true,
                        canOrderAisles = true,
                    ),
                onCheckAll = actions.onCheckAll,
                onPutBack = actions.onPutAllBack,
                onClear = actions.onClearChecked,
                onShare = { groups?.let { actions.onShare(shareText(list.name, it, other, locale)) } },
                openDialog = { dialog = it },
            )
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val panes = if (besideLists) Panes.of(maxWidth) else null
        Row(
            Modifier
                .fillMaxSize()
                .wrapContentWidth(),
        ) {
            if (panes != null) {
                ListsPane(
                    lists = state.lists,
                    shown = state.list?.id,
                    openOf = { id -> if (id == state.list?.id) open else state.openCounts[id] ?: 0 },
                    onSelect = actions.onSelectList,
                    onCreate = { dialog = ShoppingDialog.Create },
                    modifier = Modifier.width(panes.start),
                )
            }
            Box(if (panes != null) Modifier.width(panes.end).fillMaxHeight() else Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = barInset + EndSpace),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier =
                        Modifier
                            .fillMaxSize()
                            // The keyboard covers the bar, so pad by the rest of its height to keep the end reachable.
                            .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets(bottom = barInset))),
                ) {
                    item(key = "header") {
                        Header(
                            title = title,
                            state = state,
                            open = open,
                            named = besideLists,
                            header = header,
                            headActions = headActions,
                            modifier = Modifier.pageColumn(),
                        )
                    }
                    // A separate item, so the list animates as the field comes and goes. It stands open while the list is
                    // empty, and once typed in stays until "+" closes it, so adding the first item does not take it away.
                    if (!state.isLoading && (state.list?.items.isNullOrEmpty() || adding || state.newItem.isNotEmpty())) {
                        item(key = "add") {
                            AddField(
                                state,
                                addFocus,
                                actions,
                                Modifier
                                    .animateRow(this)
                                    .pageColumn()
                                    .onFocusChanged { if (it.hasFocus) adding = true },
                            )
                        }
                    }
                    item(key = "headGap") { Spacer(Modifier.animateRow(this).height(HeaderGap)) }
                    body(
                        state = state,
                        groups = groups,
                        actions = actions,
                        showDone = showDone,
                        onShowDone = { showDone = it },
                        onEdit = { editingId = it.id },
                        reorder = reorder,
                        onDrop = onDrop,
                    )
                }
                TopBar(
                    title = title,
                    collapsed = header.collapsed,
                    raised = listState.canScrollBackward,
                    scrolled = listState::scrolledBeneath,
                    actions = { headActions() },
                )
                AromaSnackbarHost(
                    snackbar,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .imePadding()
                        // While typing the bar is hidden and imePadding lifts the snackbar instead.
                        .padding(bottom = if (WindowInsets.isImeVisible) Space.s16 else LocalBottomBarInset.current + Space.s8),
                )
            }
        }
    }
    ShoppingDialogs(
        dialog = dialog,
        state = state,
        actions = actions,
        onDismiss = { dialog = null },
    )
    state.list?.let { list ->
        list.items.firstOrNull { it.id == editingId }?.let { item ->
            ItemSheet(
                item = item,
                aisles = list.aisles,
                onSave = { text, aisle -> actions.onEditItem(item, text, aisle) },
                onDismiss = { editingId = null },
            )
        }
    }
}

/** Must match the prefix [rowKey] gives open items. */
private const val OPEN = "open-"

/** Rows only move past open items of the same aisle. */
private fun ShoppingGroups.sameAisle(from: Any, to: Any): Boolean {
    val aisle = sections.firstOrNull { section -> section.items.any { rowKey(it) == from } } ?: return false
    return aisle.items.any { rowKey(it) == to }
}

/** Applies a drag's [order] to the aisle that holds those items. */
private fun ShoppingGroups.inOrder(order: List<String>?): ShoppingGroups {
    if (order.isNullOrEmpty()) return this
    val rank = order.withIndex().associate { (index, id) -> id to index }
    return copy(
        sections =
            sections.map { section ->
                if (section.items.none { it.id in rank }) {
                    section
                } else {
                    section.copy(
                        items =
                            section.items.sortedBy {
                                rank[it.id]
                                    ?: Int.MAX_VALUE
                            },
                    )
                }
            },
    )
}

@Composable
private fun ShoppingDialogs(dialog: ShoppingDialog?, state: ShoppingUiState, actions: ShoppingActions, onDismiss: () -> Unit) {
    when (dialog) {
        ShoppingDialog.Create -> {
            NameDialog(
                title = stringResource(R.string.shopping_create_list),
                initial = "",
                onConfirm = {
                    actions.onCreateList(it)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        ShoppingDialog.Rename -> {
            NameDialog(
                title = stringResource(R.string.shopping_rename_list),
                initial = state.list?.name.orEmpty(),
                onConfirm = {
                    actions.onRenameList(it)
                    onDismiss()
                },
                onDismiss = onDismiss,
            )
        }

        ShoppingDialog.Delete -> {
            AromaAlertDialog(
                onDismissRequest = onDismiss,
                title = stringResource(R.string.shopping_delete_list_title),
                text = stringResource(R.string.shopping_delete_list_message, state.list?.name.orEmpty()),
                confirmLabel = stringResource(R.string.action_delete),
                onConfirm = {
                    actions.onDeleteList()
                    onDismiss()
                },
                dismissLabel = stringResource(R.string.action_cancel),
                destructive = true,
            )
        }

        ShoppingDialog.Lists -> {
            ChoiceSheet(
                title = stringResource(R.string.shopping_switch_list),
                options = state.lists,
                selected = state.lists.firstOrNull { it.id == state.list?.id },
                optionLabel = { it.name },
                onSelect = { actions.onSelectList(it.id) },
                onDismiss = onDismiss,
            )
        }

        ShoppingDialog.Aisles -> {
            AislesSheet(
                aisles = state.list?.aisles.orEmpty(),
                onOrder = actions.onOrderAisles,
                onCreate = actions.onCreateAisle,
                onRename = actions.onRenameAisle,
                onDelete = actions.onDeleteAisle,
                onDismiss = onDismiss,
            )
        }

        null -> {}
    }
}

private fun LazyListScope.body(
    state: ShoppingUiState,
    groups: ShoppingGroups?,
    actions: ShoppingActions,
    showDone: Boolean,
    onShowDone: (Boolean) -> Unit,
    onEdit: (ShoppingItem) -> Unit,
    reorder: ListReorder,
    onDrop: () -> Unit,
) {
    when {
        state.isLoading -> {
            item(key = "loading") { Loading(Modifier.skeletonRow(this).pageColumn()) }
        }

        // No list yet: the open field above starts one with its first item.
        groups == null -> {
            item(key = "empty") { EmptyList(state.plannedRecipes, actions.onAddFromPlan, Modifier.animateOpenRow(this).pageColumn()) }
        }

        else -> {
            shoppingSections(groups, state, actions, showDone, onShowDone, onEdit, reorder, onDrop)
        }
    }
}

/** [named] when the [title] is the list's own name, as beside the lists. */
@Composable
private fun Header(
    title: String,
    state: ShoppingUiState,
    open: Int,
    named: Boolean,
    header: HeaderState,
    headActions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The list's name only where there are others to tell it from, and no count of nothing.
    val name = state.list?.name?.takeIf { !named && state.lists.size > 1 }
    val count = if (open > 0) pluralStringResource(R.plurals.shopping_open, open, open) else null
    val subtitle = listOfNotNull(name, count).joinToString(SEPARATOR).takeIf { it.isNotEmpty() }
    LargeHeader(
        title = title,
        modifier = modifier,
        state = header,
        subtitle = subtitle?.let { { Subtitle(it) } },
        actions = { headActions() },
    )
}

@Composable
private fun AddField(state: ShoppingUiState, addFocus: FocusRequester, actions: ShoppingActions, modifier: Modifier = Modifier) {
    PillField(
        value = state.newItem,
        onValueChange = actions.onNewItemChange,
        placeholder = stringResource(R.string.shopping_add_hint),
        leadingIcon = R.drawable.ic_add,
        imeAction = ImeAction.Done,
        onSubmit = actions.onAddItem,
        focusRequester = addFocus,
        capitalization = KeyboardCapitalization.Sentences,
        modifier = modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
        trailing =
            if (state.newItem.isNotBlank()) {
                { IconButton(R.drawable.ic_check, stringResource(R.string.shopping_add), actions.onAddItem) }
            } else {
                null
            },
    )
}

/** Every list with what is still open on it, the one [shown] marked, and a way to start another. */
@Composable
private fun ListsPane(
    lists: List<ShoppingListInfo>,
    shown: String?,
    openOf: (String) -> Int,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    Box(modifier.fillMaxHeight()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            modifier =
                Modifier
                    .fillMaxSize()
                    .selectableGroup(),
        ) {
            item(key = "header") {
                LargeHeader(title = stringResource(R.string.nav_shopping), modifier = Modifier.padding(bottom = HeaderGap))
            }
            items(lists, key = { it.id }) { list ->
                PaneRow(
                    name = list.name,
                    selected = list.id == shown,
                    onClick = { onSelect(list.id) },
                    count = openOf(list.id),
                    modifier = Modifier.animateRow(this),
                )
            }
            item(key = "new") { PaneAddRow(stringResource(R.string.shopping_create_list), onCreate) }
        }
        StatusBarEdge(scrolled = listState::scrolledBeneath)
    }
}

/** Only entries that would change something are shown. */
private data class MenuChoices(
    val canSwitch: Boolean,
    val canCreate: Boolean,
    val canCheckAll: Boolean,
    val canPutBack: Boolean,
    val canOrderAisles: Boolean,
)

/** Whole-list actions first, then list management. */
@Composable
private fun ListMenu(
    choices: MenuChoices,
    onCheckAll: () -> Unit,
    onPutBack: () -> Unit,
    onClear: () -> Unit,
    onShare: () -> Unit,
    openDialog: (ShoppingDialog) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val choose = { action: () -> Unit ->
        open = false
        action()
    }
    Box {
        IconButton(
            R.drawable.ic_more_horiz,
            stringResource(R.string.action_more),
            onClick = { open = true },
            place = IconButtonPlace.Header,
        )
        AromaDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (choices.canCheckAll) {
                AromaMenuItem(stringResource(R.string.shopping_check_all), R.drawable.ic_done_all, onClick = {
                    choose(onCheckAll)
                })
            }
            if (choices.canPutBack) {
                AromaMenuItem(stringResource(R.string.shopping_put_back_all), R.drawable.ic_put_back, onClick = { choose(onPutBack) })
                AromaMenuItem(stringResource(R.string.shopping_clear_done), R.drawable.ic_delete, onClick = { choose(onClear) })
            }
            if (choices.canOrderAisles) {
                AromaMenuItem(stringResource(R.string.shopping_order_aisles), R.drawable.ic_reorder, onClick = {
                    choose { openDialog(ShoppingDialog.Aisles) }
                })
            }
            if (choices.canCheckAll) {
                AromaMenuItem(
                    stringResource(R.string.shopping_share),
                    R.drawable.ic_share,
                    onClick = { choose(onShare) },
                )
            }
            if (choices.canSwitch) {
                AromaMenuItem(stringResource(R.string.shopping_switch_list), R.drawable.ic_basket, onClick = {
                    choose { openDialog(ShoppingDialog.Lists) }
                })
            }
            if (choices.canCreate) {
                AromaMenuItem(
                    stringResource(R.string.shopping_create_list),
                    R.drawable.ic_add,
                    onClick = { choose { openDialog(ShoppingDialog.Create) } },
                )
            }
            AromaMenuItem(
                stringResource(R.string.shopping_rename_list),
                R.drawable.ic_edit,
                onClick = { choose { openDialog(ShoppingDialog.Rename) } },
            )
            AromaMenuItem(
                stringResource(R.string.shopping_delete_list),
                R.drawable.ic_delete,
                onClick = { choose { openDialog(ShoppingDialog.Delete) } },
                destructive = true,
            )
        }
    }
}

/** Skeleton line widths for an aisle name and its items. */
private val HeadWidth = 96.dp
private val LineWidths = listOf(176.dp, 128.dp, 216.dp, 152.dp, 192.dp)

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
