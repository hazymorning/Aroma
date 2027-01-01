package app.aroma.feature.settings

import androidx.compose.foundation.layout.Box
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
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.Edit
import app.aroma.ui.components.EditDialog
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.editActions
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.theme.AromaTheme

@Immutable
data class OrganizersUiState(val categories: List<OrganizerUse> = emptyList(), val tags: List<OrganizerUse> = emptyList())

data class OrganizersActions(
    val onBack: (() -> Unit)? = {},
    val onCreate: (OrganizerKind, String) -> Unit = { _, _ -> },
    val onRename: (id: String, name: String) -> Unit = { _, _ -> },
    val onDelete: (id: String) -> Unit = {},
)

@Composable
internal fun OrganizersScreen(state: OrganizersUiState, actions: OrganizersActions) {
    var kind by rememberSaveable { mutableStateOf(OrganizerKind.Category) }
    var edit by rememberSaveable(stateSaver = Edit.Saver) { mutableStateOf(null) }
    val onEdit = { of: OrganizerKind, change: Edit ->
        kind = of
        edit = change
    }
    TopicPage(SettingsTopic.Organizers, actions.onBack) {
        OrganizerGroup(OrganizerKind.Category, state.categories, onEdit, first = true)
        OrganizerGroup(OrganizerKind.Tag, state.tags, onEdit, first = false)
    }
    edit?.let { OrganizerDialog(kind, it, actions, onDismiss = { edit = null }) }
}

@Composable
private fun OrganizerGroup(kind: OrganizerKind, uses: List<OrganizerUse>, onEdit: (OrganizerKind, Edit) -> Unit, first: Boolean) {
    val isCategory = kind == OrganizerKind.Category
    var menuFor by remember { mutableStateOf<String?>(null) }
    Group(stringResource(if (isCategory) R.string.recipes_categories else R.string.recipes_tags), first) {
        uses.forEach { use ->
            Box {
                SettingsRow(
                    title = use.name,
                    value = pluralStringResource(R.plurals.recipe_count, use.recipes, use.recipes),
                    onClick = { menuFor = use.id },
                    trailing = {
                        DecorativeIcon(
                            R.drawable.ic_more_horiz,
                            AromaTheme.colors.inkSecondary,
                            Modifier.onEndMargin(R.drawable.ic_more_horiz),
                        )
                    },
                )
                AromaDropdownMenu(
                    expanded = menuFor == use.id,
                    onDismiss = { menuFor = null },
                    actions =
                        editActions(stringResource(R.string.action_rename), stringResource(R.string.action_delete)) {
                            onEdit(kind, Edit(it, use.id, use.name))
                        },
                )
            }
            Separator()
        }
        AddRow(
            stringResource(if (isCategory) R.string.organizers_new_category else R.string.organizers_new_tag),
            onClick = { onEdit(kind, Edit(Edit.Kind.Create)) },
        )
    }
}

@Composable
private fun OrganizerDialog(kind: OrganizerKind, edit: Edit, actions: OrganizersActions, onDismiss: () -> Unit) {
    val isCategory = kind == OrganizerKind.Category
    EditDialog(
        edit = edit,
        createTitle = stringResource(if (isCategory) R.string.organizers_new_category else R.string.organizers_new_tag),
        renameTitle = stringResource(if (isCategory) R.string.organizers_rename_category else R.string.organizers_rename_tag),
        deleteTitle = stringResource(if (isCategory) R.string.organizers_delete_category_title else R.string.organizers_delete_tag_title),
        deleteText = stringResource(R.string.organizers_delete_message, edit.name),
        onCreate = { actions.onCreate(kind, it) },
        onRename = { actions.onRename(edit.id, it) },
        onDelete = { actions.onDelete(edit.id) },
        onDismiss = onDismiss,
    )
}
