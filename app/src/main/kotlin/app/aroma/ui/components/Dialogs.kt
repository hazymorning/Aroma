package app.aroma.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.aroma.R
import app.aroma.core.format.onOneLine
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

data class Edit(val kind: Kind, val id: String = "", val name: String = "") {
    enum class Kind { Create, Rename, Delete }

    companion object {
        val Saver: Saver<Edit?, List<String>> =
            Saver(
                save = { edit -> edit?.let { listOf(it.kind.name, it.id, it.name) } },
                restore = { saved -> Edit(Kind.valueOf(saved[0]), saved[1], saved[2]) },
            )
    }
}

internal fun editActions(renameLabel: String, deleteLabel: String, onEdit: (Edit.Kind) -> Unit): List<ItemAction> =
    listOf(
        ItemAction(R.drawable.ic_edit, renameLabel) { onEdit(Edit.Kind.Rename) },
        ItemAction(R.drawable.ic_delete, deleteLabel, destructive = true) { onEdit(Edit.Kind.Delete) },
    )

@Composable
internal fun EditDialog(
    edit: Edit,
    createTitle: String,
    renameTitle: String,
    deleteTitle: String,
    deleteText: String,
    onCreate: (String) -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    createLabel: String = stringResource(R.string.action_add),
) {
    when (edit.kind) {
        Edit.Kind.Create -> {
            NameDialog(createTitle, onConfirm = onCreate, onDismiss = onDismiss, confirmLabel = createLabel)
        }

        Edit.Kind.Rename -> {
            NameDialog(renameTitle, onConfirm = onRename, onDismiss = onDismiss, initial = edit.name)
        }

        Edit.Kind.Delete -> {
            DeleteDialog(deleteTitle, deleteText, onDelete, onDismiss)
        }
    }
}

@Composable
internal fun DeleteDialog(title: String, text: String, onDelete: () -> Unit, onDismiss: () -> Unit) =
    AromaAlertDialog(
        onDismiss = onDismiss,
        title = title,
        text = text,
        confirmLabel = stringResource(R.string.action_delete),
        onConfirm = {
            onDismiss()
            onDelete()
        },
        destructive = true,
    )

@Composable
internal fun AromaAlertDialog(
    onDismiss: () -> Unit,
    title: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String? = stringResource(R.string.action_cancel),
    text: String? = null,
    destructive: Boolean = false,
    confirmEnabled: Boolean = true,
    content: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(scrimAlpha = colors.scrimAlpha),
        shape = AromaTheme.shapes.box,
        containerColor = colors.bar,
        titleContentColor = colors.ink,
        textContentColor = colors.inkSecondary,
        tonalElevation = 0.dp,
        title = { Text(title, style = AromaTheme.type.dialogTitle) },
        text =
            content?.let { body -> { CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) { body() } } }
                ?: text?.let { { Text(it, style = AromaTheme.type.body, color = colors.inkSecondary) } },
        confirmButton = { DialogAction(confirmLabel, onConfirm, if (destructive) colors.error else colors.accent, confirmEnabled) },
        dismissButton = dismissLabel?.let { { DialogAction(it, onDismiss, colors.accent, enabled = true) } },
    )
}

@Composable
internal fun NameDialog(
    title: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    initial: String = "",
    confirmLabel: String = stringResource(R.string.action_save),
    label: String? = null,
    placeholder: String? = null,
    hint: String? = null,
    mayBeEmpty: Boolean = false,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    focusOnOpen: Boolean = false,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val valid = mayBeEmpty || text.isNotBlank()
    val confirm = {
        if (valid) {
            onDismiss()
            onConfirm(text.onOneLine())
        }
    }
    AromaAlertDialog(
        onDismiss = onDismiss,
        title = title,
        confirmLabel = confirmLabel,
        onConfirm = confirm,
        confirmEnabled = valid,
        content = {
            LabeledTextField(
                value = text,
                onValueChange = { text = it },
                label = label,
                fieldModifier = Modifier.focusRequester(focus),
                placeholder = placeholder,
                supportingText = hint,
                spokenName = label ?: title,
                keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = ImeAction.Done),
                onSubmit = confirm,
            )
            if (focusOnOpen) LaunchedEffect(focus) { focus.requestFocus() }
        },
    )
}

@Composable
private fun DialogAction(text: String, onClick: () -> Unit, color: Color, enabled: Boolean) {
    Box(
        Modifier
            .heightIn(min = TouchTarget)
            .clip(AromaTheme.shapes.round)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s12),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AromaTheme.type.label, color = if (enabled) color else color.copy(alpha = DISABLED))
    }
}

internal val AromaColors.scrimAlpha: Float get() = if (isDark) 0.6f else 0.32f
