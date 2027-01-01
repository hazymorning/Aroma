package app.aroma.feature.recipes

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.data.AromaError
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetEnd
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SmallNote
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** A rule from Mealie that cannot be chosen here stays as it is. */
@Composable
internal fun CookbookEditorSheet(
    cookbook: Cookbook?,
    state: CookbookEditorUiState,
    onSave: (name: String, description: String, choice: FilingChoice?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val initial = if (cookbook == null) FilingChoice() else FilingChoice.of(cookbook.rule)
    var name by rememberSaveable { mutableStateOf(cookbook?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(cookbook?.description.orEmpty()) }
    var categories by rememberSaveable { mutableStateOf(initial?.categoryIds.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(initial?.tagIds.orEmpty()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(if (cookbook == null) R.string.cookbook_new else R.string.cookbook_edit),
    ) { hideThen ->
        LaunchedEffect(state.isDone) { if (state.isDone) hideThen { dismiss() } }
        SheetGroups(
            button = {
                SheetButton(
                    stringResource(R.string.action_save),
                    onClick = { onSave(name, description, initial?.let { FilingChoice(categories, tags) }) },
                    enabled = name.isNotBlank(),
                )
                state.error?.let { SavingFailed(it, Modifier.padding(top = Space.s16)) }
            },
        ) {
            SheetGroup(stringResource(R.string.editor_name)) {
                LabeledTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = null,
                    spokenName = stringResource(R.string.editor_name),
                    modifier = Modifier.padding(horizontal = PageMargin),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                )
            }
            SheetGroup(stringResource(R.string.editor_description)) {
                LabeledTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = null,
                    spokenName = stringResource(R.string.editor_description),
                    modifier = Modifier.padding(horizontal = PageMargin),
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            val known = state.organizers
            when {
                initial == null -> {
                    val everything = cookbook?.rule == CookbookRule.Everything
                    SmallNote(stringResource(if (everything) R.string.cookbook_holds_all else R.string.cookbook_by_rule))
                }

                known != null -> {
                    val byCategory = known.categories.any { it.id in categories }
                    val byTag = known.tags.any { it.id in tags }
                    Column(Modifier.animateContentSize(Motion.state()), verticalArrangement = Arrangement.spacedBy(Space.s24)) {
                        OrganizerChoices(stringResource(R.string.cookbook_categories), known.categories, { it.id in categories }) {
                            categories = categories.toggled(it.id)
                        }
                        OrganizerChoices(stringResource(R.string.cookbook_tags), known.tags, { it.id in tags }) {
                            tags = tags.toggled(it.id)
                        }
                        // A choice in only one of the two groups needs no explaining.
                        if (byCategory == byTag) {
                            SmallNote(stringResource(if (byTag) R.string.cookbook_rule_both else R.string.cookbook_rule_hint))
                        }
                    }
                }
            }
            if (cookbook != null) {
                SheetEnd(R.drawable.ic_delete, stringResource(R.string.cookbook_delete), destructive = true) { confirmDelete = true }
            }
        }
    }
    if (confirmDelete) {
        DeleteDialog(
            title = stringResource(R.string.cookbook_delete_title),
            text = stringResource(R.string.cookbook_delete_message),
            onDelete = onDelete,
            onDismiss = { confirmDelete = false },
        )
    }
}

/** What can't be found while a cookbook is saved is the cookbook itself. */
@Composable
private fun SavingFailed(error: AromaError, modifier: Modifier = Modifier) =
    if (error is AromaError.NotFound) {
        ErrorNote(stringResource(R.string.cookbook_gone_title), stringResource(R.string.cookbook_gone_message), modifier)
    } else {
        ErrorNote(error, modifier)
    }

private fun List<String>.toggled(id: String): List<String> = if (id in this) this - id else this + id
