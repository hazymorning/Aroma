package app.aroma.feature.shopping

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingSection
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.Edit
import app.aroma.ui.components.EditDialog
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.ReorderSheet
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.editActions
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.util.Locale

/** The amount stays apart from the name as long as the text is left as it was. */
@Composable
internal fun ItemSheet(item: ShoppingItem, aisles: List<Aisle>, onSave: (String?, Aisle?) -> Unit, onDismiss: () -> Unit) {
    val locale = currentLocale()
    val initial = remember(item, locale) { IngredientFormatter.format(item, locale).readable() }
    var text by rememberSaveable { mutableStateOf(initial) }
    var aisleId by rememberSaveable { mutableStateOf(item.aisle?.id) }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.shopping_edit_item)) { hideThen ->
        val save = {
            if (text.isNotBlank()) {
                onSave(text.trim().takeIf { it != initial.trim() }, aisles.firstOrNull { it.id == aisleId })
                hideThen(onDismiss)
            }
        }
        SheetGroups(
            button = {
                SheetButton(stringResource(R.string.action_save), onClick = save, enabled = text.isNotBlank())
            },
        ) {
            LabeledTextField(
                value = text,
                onValueChange = { text = it },
                label = null,
                spokenName = stringResource(R.string.shopping_edit_item),
                modifier = Modifier.padding(horizontal = PageMargin),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onSubmit = save,
            )
            if (aisles.isNotEmpty()) {
                SheetGroup(stringResource(R.string.shopping_aisle), description = stringResource(R.string.shopping_aisle_hint)) {
                    val chosen = aisles.indexOfFirst { it.id == aisleId }
                    ChoicePills(
                        options = aisles.map { it.name } + stringResource(R.string.shopping_other),
                        selectedIndex = if (chosen >= 0) chosen else aisles.size,
                        onSelect = { aisleId = aisles.getOrNull(it)?.id },
                    )
                }
            }
        }
    }
}

/** In the order of the shop. A tap on an aisle offers to rename it or to take it off all lists. */
@Composable
internal fun AislesSheet(aisles: List<Aisle>, actions: ShoppingActions, onDismiss: () -> Unit) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    var dialog by rememberSaveable(stateSaver = Edit.Saver) { mutableStateOf(null) }
    ReorderSheet(
        title = stringResource(R.string.shopping_aisles),
        hint = stringResource(R.string.shopping_order_aisles_hint),
        items = aisles,
        key = { it.id },
        onOrder = actions.onOrderAisles,
        onDismiss = onDismiss,
        footer = {
            SecondaryButton(
                stringResource(R.string.shopping_add_aisle),
                onClick = { dialog = Edit(Edit.Kind.Create) },
                icon = R.drawable.ic_add,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Space.s12))
        },
    ) { aisle, modifier, handle ->
        Row(
            modifier
                .clickable(role = Role.Button) { menuFor = aisle.id }
                .fillMaxWidth()
                .heightIn(min = RowHeight.oneLine)
                .padding(start = Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                Text(aisle.name, style = AromaTheme.type.body)
                AromaDropdownMenu(
                    expanded = menuFor == aisle.id,
                    onDismiss = { menuFor = null },
                    actions =
                        editActions(
                            stringResource(R.string.shopping_rename_aisle),
                            stringResource(R.string.shopping_delete_aisle),
                        ) { kind ->
                            dialog = Edit(kind, aisle.id, aisle.name)
                        },
                )
            }
            Spacer(Modifier.width(Space.s16))
            handle()
        }
    }
    dialog?.let { edit ->
        EditDialog(
            edit = edit,
            createTitle = stringResource(R.string.shopping_add_aisle),
            renameTitle = stringResource(R.string.shopping_rename_aisle),
            deleteTitle = stringResource(R.string.shopping_delete_aisle_title),
            deleteText = stringResource(R.string.shopping_delete_aisle_message, edit.name),
            onCreate = actions.onCreateAisle,
            onRename = { actions.onRenameAisle(edit.id, it) },
            onDelete = { actions.onDeleteAisle(edit.id) },
            onDismiss = { dialog = null },
        )
    }
}

/** What is still to buy, by aisle and one item per line. */
internal fun shareText(name: String, open: List<ShoppingSection>, other: String, locale: Locale): String =
    buildString {
        append(name)
        open.forEach { section ->
            append("\n\n").append(section.aisle?.name ?: other)
            section.items.forEach { item -> append("\n• ").append(IngredientFormatter.format(item, locale).readable()) }
        }
    }
