package app.aroma.feature.shopping

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingGroups
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.core.model.grouped
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.Edit
import app.aroma.ui.components.EditDialog
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.Panes
import app.aroma.ui.components.SidePane
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

data class ShoppingUiState(
    val lists: List<ShoppingListInfo> = emptyList(),
    val list: ShoppingList? = null,
    val isLoading: Boolean = true,
    val movingSoon: Map<String, Boolean> = emptyMap(),
    /** Recipes planned for the coming days, whose ingredients the empty list offers to add. */
    val plannedRecipes: Int = 0,
    val openCounts: Map<String, Int> = emptyMap(),
) {
    val groups: ShoppingGroups = list?.grouped(movingSoon) ?: ShoppingGroups()
}

data class ShoppingActions(
    val onAddItem: (text: String) -> Unit = {},
    val onToggle: (ShoppingItem) -> Unit = {},
    val onDelete: (ShoppingItem) -> Unit = {},
    val onEditItem: (ShoppingItem, newText: String?, Aisle?) -> Unit = { _, _, _ -> },
    val onReorder: (itemIds: List<String>) -> Unit = {},
    val onOrderAisles: (aisleIds: List<String>) -> Unit = {},
    val onCreateAisle: (name: String) -> Unit = {},
    val onRenameAisle: (id: String, name: String) -> Unit = { _, _ -> },
    val onDeleteAisle: (id: String) -> Unit = {},
    val onCheckAll: () -> Unit = {},
    val onPutAllBack: () -> Unit = {},
    val onClearChecked: () -> Unit = {},
    val onShare: (text: String) -> Unit = {},
    val onGoShopping: () -> Unit = {},
    val onSelectList: (id: String) -> Unit = {},
    val onCreateList: (name: String) -> Unit = {},
    val onRenameList: (name: String) -> Unit = {},
    val onDeleteList: () -> Unit = {},
    val onAddFromPlan: () -> Unit = {},
)

private enum class ShoppingDialog(val edit: Edit.Kind? = null) {
    Create(Edit.Kind.Create),
    Rename(Edit.Kind.Rename),
    Delete(Edit.Kind.Delete),
    Lists,
    Aisles,
}

@Composable
internal fun ShoppingScreen(
    state: ShoppingUiState,
    actions: ShoppingActions,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    newItem: NewItemState = rememberNewItemState(),
) {
    var dialog by rememberSaveable { mutableStateOf<ShoppingDialog?>(null) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val list = key(state.list?.id) { rememberLazyListState() }
    FollowTabBar(list)
    val header = rememberHeaderState(list)
    FocusNewItem(newItem, state.isLoading, list, header)
    val besideLists = LocalWindowLayout.current.listBesideDetail
    val title = state.list?.name?.takeIf { besideLists } ?: stringResource(R.string.nav_shopping)
    val headActions: @Composable () -> Unit = {
        HeadActions(
            state = state,
            actions = actions,
            onAdd = { if (header.collapsed) newItem.ask() else newItem.toggle() },
            openDialog = { dialog = it },
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = if (besideLists) Panes.of(maxWidth) else null
        Row(Modifier.fillMaxSize().wrapContentWidth()) {
            if (panes != null) {
                ListsPane(state, actions.onSelectList, onCreate = { dialog = ShoppingDialog.Create }, Modifier.width(panes.start))
            }
            Box(if (panes != null) Modifier.width(panes.end).fillMaxHeight() else Modifier.fillMaxSize()) {
                ItemList(state, actions, list, newItem, onEdit = { editing = it.id }) { Header(title, state, header, headActions) }
                TopBar(title = title, collapsed = header.collapsed, scrolled = list::scrolledBeneath, actions = headActions)
                AromaSnackbarHost(
                    snackbar,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .imePadding()
                        .padding(bottom = if (WindowInsets.isImeVisible) Space.s16 else LocalBottomBarInset.current + Space.s8),
                )
            }
        }
    }
    ShoppingDialogs(dialog, state, actions, onDismiss = { dialog = null })
    state.list?.items?.firstOrNull { it.id == editing }?.let { item ->
        ItemSheet(
            item = item,
            aisles = state.list.aisles,
            onSave = { text, aisle -> actions.onEditItem(item, text, aisle) },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun ShoppingDialogs(dialog: ShoppingDialog?, state: ShoppingUiState, actions: ShoppingActions, onDismiss: () -> Unit) {
    dialog?.edit?.let { kind ->
        val name = state.list?.name.orEmpty()
        EditDialog(
            edit = Edit(kind, name = name),
            createTitle = stringResource(R.string.shopping_create_list),
            renameTitle = stringResource(R.string.shopping_rename_list),
            deleteTitle = stringResource(R.string.shopping_delete_list_title),
            deleteText = stringResource(R.string.shopping_delete_list_message, name),
            onCreate = actions.onCreateList,
            onRename = actions.onRenameList,
            onDelete = actions.onDeleteList,
            onDismiss = onDismiss,
            createLabel = stringResource(R.string.action_save),
        )
    }
    if (dialog == ShoppingDialog.Aisles) AislesSheet(state.list?.aisles.orEmpty(), actions, onDismiss)
    if (dialog == ShoppingDialog.Lists) {
        ChoiceSheet(
            title = stringResource(R.string.shopping_switch_list),
            options = state.lists,
            selected = state.lists.firstOrNull { it.id == state.list?.id },
            optionLabel = { it.name },
            onSelect = { actions.onSelectList(it.id) },
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun Header(title: String, state: ShoppingUiState, header: HeaderState, actions: @Composable () -> Unit) {
    val besideLists = LocalWindowLayout.current.listBesideDetail
    val open = state.groups.open
    val name = state.list?.name?.takeIf { !besideLists && state.lists.size > 1 }
    val count = if (open > 0) pluralStringResource(R.plurals.shopping_open, open, open) else null
    val subtitle = listOfNotNull(name, count).joinToString(SEPARATOR).takeIf { it.isNotEmpty() }
    LargeHeader(
        title = title,
        modifier = Modifier.pageColumn(),
        state = header,
        subtitle = subtitle?.let { { Subtitle(it) } },
        actions = actions,
    )
}

/** Shopping mode is there while something is open, and "+" while the list has items: an empty one keeps its field open. */
@Composable
private fun HeadActions(state: ShoppingUiState, actions: ShoppingActions, onAdd: () -> Unit, openDialog: (ShoppingDialog) -> Unit) {
    val list = state.list ?: return
    Row {
        if (state.groups.open > 0) {
            IconButton(R.drawable.ic_cart, stringResource(R.string.shopping_mode_on), actions.onGoShopping, place = IconButtonPlace.Header)
        }
        if (list.items.isNotEmpty()) {
            IconButton(R.drawable.ic_add, stringResource(R.string.shopping_add_hint), onAdd, place = IconButtonPlace.Header)
        }
        Box {
            var menuOpen by remember { mutableStateOf(false) }
            IconButton(R.drawable.ic_more_horiz, stringResource(R.string.action_more), { menuOpen = true }, place = IconButtonPlace.Header)
            AromaDropdownMenu(menuOpen, onDismiss = { menuOpen = false }, listActions(list, state, actions, openDialog))
        }
    }
}

/** Choices that would change nothing are left out. On a wide window, lists are switched and started beside this one. */
@Composable
@ReadOnlyComposable
private fun listActions(
    list: ShoppingList,
    state: ShoppingUiState,
    actions: ShoppingActions,
    openDialog: (ShoppingDialog) -> Unit,
): List<ItemAction> {
    val besideLists = LocalWindowLayout.current.listBesideDetail
    val groups = state.groups
    val other = stringResource(R.string.shopping_other)
    val locale = currentLocale()
    return buildList {
        if (groups.open > 0) {
            add(ItemAction(R.drawable.ic_done_all, stringResource(R.string.shopping_check_all), onClick = actions.onCheckAll))
        }
        if (groups.checked.isNotEmpty()) {
            add(ItemAction(R.drawable.ic_put_back, stringResource(R.string.shopping_put_back_all), onClick = actions.onPutAllBack))
            add(ItemAction(R.drawable.ic_delete, stringResource(R.string.shopping_clear_done), onClick = actions.onClearChecked))
        }
        add(ItemAction(R.drawable.ic_reorder, stringResource(R.string.shopping_order_aisles)) { openDialog(ShoppingDialog.Aisles) })
        if (groups.open > 0) {
            val share = { actions.onShare(shareText(list.name, groups.sections, other, locale)) }
            add(ItemAction(R.drawable.ic_share, stringResource(R.string.shopping_share), onClick = share))
        }
        if (!besideLists && state.lists.size > 1) {
            add(ItemAction(R.drawable.ic_basket, stringResource(R.string.shopping_switch_list)) { openDialog(ShoppingDialog.Lists) })
        }
        if (!besideLists) {
            add(ItemAction(R.drawable.ic_add, stringResource(R.string.shopping_create_list)) { openDialog(ShoppingDialog.Create) })
        }
        add(ItemAction(R.drawable.ic_edit, stringResource(R.string.shopping_rename_list)) { openDialog(ShoppingDialog.Rename) })
        val delete = { openDialog(ShoppingDialog.Delete) }
        add(ItemAction(R.drawable.ic_delete, stringResource(R.string.shopping_delete_list), destructive = true, delete))
    }
}

@Composable
private fun ListsPane(state: ShoppingUiState, onSelect: (String) -> Unit, onCreate: () -> Unit, modifier: Modifier = Modifier) {
    SidePane(modifier) {
        item(key = "header") { LargeHeader(stringResource(R.string.nav_shopping), Modifier.padding(bottom = HeaderGap)) }
        items(state.lists, key = { it.id }) { list ->
            val shown = list.id == state.list?.id
            PaneRow(
                name = list.name,
                selected = shown,
                onClick = { onSelect(list.id) },
                count = if (shown) state.groups.open else state.openCounts[list.id],
                modifier = Modifier.animateRow(this),
            )
        }
        item(key = "new") { PaneAddRow(stringResource(R.string.shopping_create_list), onCreate) }
    }
}
