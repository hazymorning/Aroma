package app.aroma.feature.shopping

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import app.aroma.R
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
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeadCircleIn
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.PaneAddRow
import app.aroma.ui.components.PaneRow
import app.aroma.ui.components.SidePane
import app.aroma.ui.components.SidePaneWidth
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.TitleChoice
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.headOf
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.BarMargin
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

/** So wide are the rows of the list at most. */
internal val ListWidth = 720.dp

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
    FocusNewItem(newItem, state.isLoading)
    val besideLists = LocalWindowLayout.current.listBesideDetail
    val title = state.list?.name ?: stringResource(R.string.nav_shopping)
    val switchList = TitleChoice(stringResource(R.string.shopping_switch_list)) { dialog = ShoppingDialog.Lists }
    val menu: @Composable () -> Unit = { ListMenu(state, actions, openDialog = { dialog = it }) }
    Row(Modifier.fillMaxSize()) {
        if (besideLists) {
            ListsPane(state, actions.onSelectList, onCreate = { dialog = ShoppingDialog.Create }, Modifier.width(SidePaneWidth))
        }
        val lift = newItemLift()
        GlassPage(
            bars = {
                TopBar(title, header.collapsed, state = header, columnWidth = ListWidth, columnAlignment = Alignment.Start) { menu() }
                AromaSnackbarHost(
                    snackbar,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = lift + NewItemHeight + Space.s8),
                )
                // Without a list, the first item starts one.
                if (!state.isLoading) {
                    NewItemBar(
                        newItem = newItem,
                        onAdd = actions.onAddItem,
                        onGoShopping = actions.onGoShopping.takeIf { state.groups.open > 0 },
                        modifier =
                            Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = BarMargin, end = BarMargin, bottom = lift)
                                .widthIn(max = ListWidth - BarMargin * 2),
                    )
                }
            },
            modifier = Modifier.weight(1f).imePadding(),
            foot = lift + NewItemHeight,
            head = { headOf(list.scrolledBeneath()) },
        ) {
            ItemList(state, actions, list, foot = lift + NewItemHeight, onEdit = { editing = it.id }) {
                Header(title, state, header, switchList.takeIf { !besideLists && state.lists.size > 1 })
            }
        }
    }
    ShoppingDialogs(dialog, state, actions, onCreate = { dialog = ShoppingDialog.Create }, onDismiss = { dialog = null })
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
private fun ShoppingDialogs(
    dialog: ShoppingDialog?,
    state: ShoppingUiState,
    actions: ShoppingActions,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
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
            newLabel = stringResource(R.string.shopping_create_list),
            onNew = onCreate,
        )
    }
}

@Composable
private fun Header(title: String, state: ShoppingUiState, header: HeaderState, choice: TitleChoice?) {
    val open = state.groups.open
    val count = if (open > 0) pluralStringResource(R.plurals.shopping_open, open, open) else null
    LargeHeader(
        title = title,
        modifier = Modifier.widthIn(max = ListWidth),
        state = header,
        subtitle = count?.let { { Subtitle(it) } },
        choice = choice,
    )
}

@Composable
private fun ListMenu(state: ShoppingUiState, actions: ShoppingActions, openDialog: (ShoppingDialog) -> Unit) {
    val list = state.list ?: return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(R.drawable.ic_more_horiz, stringResource(R.string.action_more), { open = true }, place = IconButtonPlace.Header)
        AromaDropdownMenu(
            open,
            onDismiss = { open = false },
            listActions(list, state, actions, openDialog),
            signIn = HeadCircleIn,
        )
    }
}

/** Choices that would change nothing are left out. With several lists, a new one is started where they are switched. */
@Composable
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
            add(ItemAction(R.drawable.ic_clear_done, stringResource(R.string.shopping_clear_done), onClick = actions.onClearChecked))
        }
        add(ItemAction(R.drawable.ic_reorder, stringResource(R.string.shopping_order_aisles)) { openDialog(ShoppingDialog.Aisles) })
        if (groups.open > 0) {
            val share = { actions.onShare(shareText(list.name, groups.sections, other, locale)) }
            add(ItemAction(R.drawable.ic_share, stringResource(R.string.shopping_share), onClick = share))
        }
        if (!besideLists && state.lists.size == 1) {
            add(ItemAction(R.drawable.ic_add, stringResource(R.string.shopping_create_list)) { openDialog(ShoppingDialog.Create) })
        }
        add(ItemAction(R.drawable.ic_edit, stringResource(R.string.shopping_rename_list)) { openDialog(ShoppingDialog.Rename) })
        val delete = { openDialog(ShoppingDialog.Delete) }
        add(ItemAction(R.drawable.ic_delete, stringResource(R.string.shopping_delete_list), destructive = true, onClick = delete))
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
