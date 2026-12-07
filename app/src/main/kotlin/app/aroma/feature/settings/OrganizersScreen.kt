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
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.data.repository.OrganizerUse
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.AromaMenuItem
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin

/** Lists are null while loading. */
@Immutable
data class OrganizersUiState(val categories: List<OrganizerUse>? = null, val tags: List<OrganizerUse>? = null)

data class OrganizersActions(
    val onBack: () -> Unit = {},
    val onCreate: (OrganizerKind, String) -> Unit = { _, _ -> },
    val onRename: (Organizer, String) -> Unit = { _, _ -> },
    val onDelete: (Organizer) -> Unit = {},
)

@Composable
fun OrganizersScreen(state: OrganizersUiState, actions: OrganizersActions, modifier: Modifier = Modifier) {
    DetailPage(title = stringResource(R.string.organizers_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            OrganizerGroup(OrganizerKind.Category, state.categories, actions, first = true)
            OrganizerGroup(OrganizerKind.Tag, state.tags, actions)
        }
    }
}

/** One kind's organizers with their recipe counts; a tap offers rename and delete, and the last row adds one. */
@Composable
private fun OrganizerGroup(kind: OrganizerKind, uses: List<OrganizerUse>?, actions: OrganizersActions, first: Boolean = false) {
    val isCategory = kind == OrganizerKind.Category
    var menuFor by remember { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable(stateSaver = Edit.Saver) { mutableStateOf(null) }
    val addLabel = stringResource(if (isCategory) R.string.organizers_new_category else R.string.organizers_new_tag)
    Group(stringResource(if (isCategory) R.string.recipes_categories else R.string.recipes_tags), first) {
        uses.orEmpty().forEach { use ->
            val organizer = use.organizer
            Box {
                SettingsRow(
                    title = organizer.name,
                    value = pluralStringResource(R.plurals.recipe_count, use.recipes, use.recipes),
                    onClick = { menuFor = organizer.id },
                    chevron = false,
                )
                AromaDropdownMenu(expanded = menuFor == organizer.id, onDismiss = { menuFor = null }) {
                    AromaMenuItem(stringResource(R.string.action_rename), R.drawable.ic_edit, {
                        menuFor = null
                        dialog = Edit(Edit.Kind.Rename, organizer.id, organizer.name)
                    })
                    AromaMenuItem(stringResource(R.string.action_delete), R.drawable.ic_delete, {
                        menuFor = null
                        dialog = Edit(Edit.Kind.Delete, organizer.id, organizer.name)
                    }, destructive = true)
                }
            }
            Separator(start = SettingsTextEdge)
        }
        SettingsRow(
            title = addLabel,
            icon = R.drawable.ic_add,
            onClick = { dialog = Edit(Edit.Kind.Create) },
            chevron = false,
            titleColor = AromaTheme.colors.accent,
        )
    }
    val shown = dialog ?: return
    val organizer = Organizer(shown.id, shown.name)
    EditDialog(
        kind = shown.kind,
        name = shown.name,
        createTitle = addLabel,
        renameTitle = stringResource(if (isCategory) R.string.organizers_rename_category else R.string.organizers_rename_tag),
        deleteTitle = stringResource(if (isCategory) R.string.organizers_delete_category_title else R.string.organizers_delete_tag_title),
        deleteText = stringResource(R.string.organizers_delete_message, shown.name),
        onCreate = { actions.onCreate(kind, it) },
        onRename = { actions.onRename(organizer, it) },
        onDelete = { actions.onDelete(organizer) },
        onDismiss = { dialog = null },
    )
}
