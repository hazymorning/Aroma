package app.aroma.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.OrganizerUse
import app.aroma.ui.components.AddRow
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Edit
import app.aroma.ui.components.EditDialog
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.editActions
import app.aroma.ui.theme.PageMargin

@Immutable
data class OrganizersUiState(val categories: List<OrganizerUse> = emptyList(), val tags: List<OrganizerUse> = emptyList())

data class OrganizersActions(
    val onBack: () -> Unit = {},
    val onCreate: (OrganizerKind, String) -> Unit = { _, _ -> },
    val onRename: (id: String, name: String) -> Unit = { _, _ -> },
    val onDelete: (id: String) -> Unit = {},
)

@Composable
internal fun OrganizersScreen(state: OrganizersUiState, actions: OrganizersActions) {
    DetailPage(title = stringResource(R.string.organizers_title), onBack = actions.onBack) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            OrganizerGroup(OrganizerKind.Category, state.categories, actions, first = true)
            OrganizerGroup(OrganizerKind.Tag, state.tags, actions)
        }
    }
}

@Composable
private fun OrganizerGroup(kind: OrganizerKind, uses: List<OrganizerUse>, actions: OrganizersActions, first: Boolean = false) {
    val isCategory = kind == OrganizerKind.Category
    var menuFor by remember { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable(stateSaver = Edit.Saver) { mutableStateOf(null) }
    val addLabel = stringResource(if (isCategory) R.string.organizers_new_category else R.string.organizers_new_tag)
    Group(stringResource(if (isCategory) R.string.recipes_categories else R.string.recipes_tags), first) {
        uses.forEach { use ->
            Box {
                SettingsRow(
                    title = use.name,
                    value = pluralStringResource(R.plurals.recipe_count, use.recipes, use.recipes),
                    onClick = { menuFor = use.id },
                    chevron = false,
                )
                AromaDropdownMenu(
                    expanded = menuFor == use.id,
                    onDismiss = { menuFor = null },
                    actions =
                        editActions(stringResource(R.string.action_rename), stringResource(R.string.action_delete)) {
                            dialog = Edit(it, use.id, use.name)
                        },
                )
            }
            Separator(start = SettingsTextEdge)
        }
        AddRow(addLabel, onClick = { dialog = Edit(Edit.Kind.Create) })
    }
    val shown = dialog ?: return
    EditDialog(
        edit = shown,
        createTitle = addLabel,
        renameTitle = stringResource(if (isCategory) R.string.organizers_rename_category else R.string.organizers_rename_tag),
        deleteTitle = stringResource(if (isCategory) R.string.organizers_delete_category_title else R.string.organizers_delete_tag_title),
        deleteText = stringResource(R.string.organizers_delete_message, shown.name),
        onCreate = { actions.onCreate(kind, it) },
        onRename = { actions.onRename(shown.id, it) },
        onDelete = { actions.onDelete(shown.id) },
        onDismiss = { dialog = null },
    )
}
