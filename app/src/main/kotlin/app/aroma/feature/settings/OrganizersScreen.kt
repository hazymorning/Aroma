package app.aroma.feature.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.data.repository.OrganizerUse
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.AromaMenuItem
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.TonalBox
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

/** The categories and the tags, each with how many recipes it is on; null while they load. */
@Immutable
data class OrganizersUiState(val categories: List<OrganizerUse>? = null, val tags: List<OrganizerUse>? = null)

data class OrganizersActions(
    val onBack: () -> Unit = {},
    val onCreate: (OrganizerKind, String) -> Unit = { _, _ -> },
    val onRename: (Organizer, String) -> Unit = { _, _ -> },
    val onDelete: (Organizer) -> Unit = {},
)

/**
 * The categories and tags the recipes are filed under, in two groups, each with how many recipes it
 * is on. A tap on one offers to rename or remove it; the last row of a group makes a new one.
 */
@Composable
fun OrganizersScreen(state: OrganizersUiState, actions: OrganizersActions, modifier: Modifier = Modifier) {
    var dialog by rememberSaveable(stateSaver = OrganizerDialog.Saver) { mutableStateOf(null) }
    DetailPage(title = stringResource(R.string.organizers_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            OrganizerGroup(
                title = stringResource(R.string.recipes_categories),
                uses = state.categories,
                addLabel = stringResource(R.string.organizers_new_category),
                onAdd = { dialog = OrganizerDialog(OrganizerDialog.Kind.Create, OrganizerKind.Category, "", "") },
                onRename = { dialog = OrganizerDialog(OrganizerDialog.Kind.Rename, OrganizerKind.Category, it.id, it.name) },
                onDelete = { dialog = OrganizerDialog(OrganizerDialog.Kind.Delete, OrganizerKind.Category, it.id, it.name) },
                modifier = Modifier.padding(top = HeaderGap),
            )
            OrganizerGroup(
                title = stringResource(R.string.recipes_tags),
                uses = state.tags,
                addLabel = stringResource(R.string.organizers_new_tag),
                onAdd = { dialog = OrganizerDialog(OrganizerDialog.Kind.Create, OrganizerKind.Tag, "", "") },
                onRename = { dialog = OrganizerDialog(OrganizerDialog.Kind.Rename, OrganizerKind.Tag, it.id, it.name) },
                onDelete = { dialog = OrganizerDialog(OrganizerDialog.Kind.Delete, OrganizerKind.Tag, it.id, it.name) },
                modifier = Modifier.padding(top = SectionGap),
            )
            Spacer(Modifier.navigationBarsPadding().height(SectionGap))
        }
    }
    val shown = dialog ?: return
    val organizer = Organizer(shown.id, shown.name)
    val isCategory = shown.organizerKind == OrganizerKind.Category
    when (shown.kind) {
        OrganizerDialog.Kind.Create -> {
            NameDialog(
                title = stringResource(if (isCategory) R.string.organizers_new_category else R.string.organizers_new_tag),
                initial = "",
                confirmLabel = stringResource(R.string.action_add),
                onConfirm = {
                    actions.onCreate(shown.organizerKind, it)
                    dialog = null
                },
                onDismiss = { dialog = null },
            )
        }

        OrganizerDialog.Kind.Rename -> {
            NameDialog(
                title = stringResource(if (isCategory) R.string.organizers_rename_category else R.string.organizers_rename_tag),
                initial = shown.name,
                onConfirm = {
                    actions.onRename(organizer, it)
                    dialog = null
                },
                onDismiss = { dialog = null },
            )
        }

        OrganizerDialog.Kind.Delete -> {
            AromaAlertDialog(
                onDismissRequest = { dialog = null },
                title = stringResource(if (isCategory) R.string.organizers_delete_category_title else R.string.organizers_delete_tag_title),
                text = stringResource(R.string.organizers_delete_message, shown.name),
                confirmLabel = stringResource(R.string.action_delete),
                onConfirm = {
                    actions.onDelete(organizer)
                    dialog = null
                },
                dismissLabel = stringResource(R.string.action_cancel),
                destructive = true,
            )
        }
    }
}

/** One group: its organizers, each with its menu, and the row that makes a new one. */
@Composable
private fun OrganizerGroup(
    title: String,
    uses: List<OrganizerUse>?,
    addLabel: String,
    onAdd: () -> Unit,
    onRename: (Organizer) -> Unit,
    onDelete: (Organizer) -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    GroupHead(title, modifier.padding(bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues()) {
        uses.orEmpty().forEach { use ->
            val organizer = use.organizer
            Box {
                SettingsRow(
                    title = organizer.name,
                    value = pluralStringResource(R.plurals.recipe_count, use.recipes, use.recipes),
                    onClick = { menuFor = organizer.id },
                    chevron = false,
                )
                AromaDropdownMenu(expanded = menuFor == organizer.id, onDismissRequest = { menuFor = null }) {
                    AromaMenuItem(stringResource(R.string.action_rename), R.drawable.ic_edit, {
                        menuFor = null
                        onRename(organizer)
                    })
                    AromaMenuItem(stringResource(R.string.action_delete), R.drawable.ic_delete, {
                        menuFor = null
                        onDelete(organizer)
                    }, destructive = true)
                }
            }
            Separator(start = SettingsTextEdge)
        }
        SettingsRow(title = addLabel, icon = R.drawable.ic_add, onClick = onAdd, chevron = false, titleColor = AromaTheme.colors.accent)
    }
}

/** What the page asks about: a new category or tag, or a new name for one or its removal. */
private data class OrganizerDialog(
    val kind: Kind,
    val organizerKind: OrganizerKind,
    val id: String,
    val name: String,
) {
    enum class Kind { Create, Rename, Delete }

    companion object {
        /** Keeps the question open while Android rebuilds the screen. */
        val Saver: Saver<OrganizerDialog?, List<String>> =
            Saver(
                save = { dialog -> dialog?.let { listOf(it.kind.name, it.organizerKind.name, it.id, it.name) } },
                restore = { saved -> OrganizerDialog(Kind.valueOf(saved[0]), OrganizerKind.valueOf(saved[1]), saved[2], saved[3]) },
            )
    }
}
