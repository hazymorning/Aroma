package app.aroma.feature.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import app.aroma.core.model.Organizer
import app.aroma.core.model.Organizers
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SegmentGap
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.Text
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/**
 * A cookbook to make, or [cookbook] to change: its name and description, and which recipes it holds,
 * by their categories and tags. A rule from Mealie the user could not have made stays as it is, and
 * says so. A cookbook that is there can be deleted, as [onDelete] does, once that is confirmed.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CookbookEditorSheet(
    cookbook: Cookbook?,
    organizers: Organizers?,
    onSave: (name: String, description: String, choice: FilingChoice?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onDelete: (() -> Unit)? = null,
) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val initial = cookbook?.let { FilingChoice.of(it.rule) }
    // A cookbook made here, or one whose rule the user could have made, has its recipes chosen here.
    val choosable = cookbook == null || initial != null
    var name by rememberSaveable { mutableStateOf(cookbook?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(cookbook?.description.orEmpty()) }
    var categories by rememberSaveable { mutableStateOf(initial?.categoryIds.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(initial?.tagIds.orEmpty()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    AromaBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(if (cookbook == null) R.string.cookbook_new else R.string.cookbook_edit),
        modifier = modifier,
        sheetState = sheetState,
        titleAction =
            onDelete?.let {
                { IconButton(R.drawable.ic_delete, stringResource(R.string.cookbook_delete), { confirmDelete = true }) }
            },
    ) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PageMargin),
            verticalArrangement = Arrangement.spacedBy(Space.s16),
        ) {
            LabeledTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.editor_name),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
            LabeledTextField(
                value = description,
                onValueChange = { description = it },
                label = stringResource(R.string.editor_description),
                singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            if (choosable) {
                organizers?.let { known ->
                    Choices(stringResource(R.string.cookbook_categories), known.categories, categories) { categories = it }
                    Choices(stringResource(R.string.cookbook_tags), known.tags, tags) { tags = it }
                }
                Hint(
                    stringResource(
                        if (categories.isNotEmpty() &&
                            tags.isNotEmpty()
                        ) {
                            R.string.cookbook_rule_both
                        } else {
                            R.string.cookbook_rule_hint
                        },
                    ),
                )
            } else {
                Hint(
                    stringResource(
                        if (cookbook?.rule ==
                            CookbookRule.Everything
                        ) {
                            R.string.cookbook_holds_all
                        } else {
                            R.string.cookbook_by_rule
                        },
                    ),
                )
            }
        }
        SheetFooter {
            PrimaryButton(
                text = stringResource(R.string.action_save),
                onClick = {
                    val choice = if (choosable) FilingChoice(categories, tags) else null
                    scope.hideThen(sheetState) { onSave(name.trim(), description.trim(), choice) }
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (confirmDelete && onDelete != null) {
        AromaAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.cookbook_delete_title),
            text = stringResource(R.string.cookbook_delete_message),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                scope.hideThen(sheetState, onDelete)
            },
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
        )
    }
}

/** A group of categories or tags to choose from, the [chosen] ones, by id, on the sage wash. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(title: String, options: List<Organizer>, chosen: List<String>, onChange: (List<String>) -> Unit) {
    if (options.isEmpty()) return
    Column {
        GroupHead(title, Modifier.padding(bottom = Space.s8))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(SegmentGap), verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
            options.forEach { option ->
                val selected = option.id in chosen
                Segment(text = option.name, selected = selected, onClick = {
                    onChange(
                        if (selected) {
                            chosen - option.id
                        } else {
                            chosen +
                                option.id
                        },
                    )
                })
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = AromaTheme.type.bodySmall, color = AromaTheme.colors.inkSecondary)
}
