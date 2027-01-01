package app.aroma.ui.components

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import app.aroma.R
import app.aroma.core.format.onOneLine
import app.aroma.ui.theme.AromaColors
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalGround
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.PressTintOnButton
import app.aroma.ui.theme.Space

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
internal fun DeleteDialog(
    title: String,
    text: String,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String = stringResource(R.string.action_delete),
) = AromaAlertDialog(
    onDismiss = onDismiss,
    title = title,
    text = text,
    confirmLabel = confirmLabel,
    onConfirm = {
        onDismiss()
        onDelete()
    },
    destructive = true,
)

@OptIn(ExperimentalMaterial3Api::class)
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
    BasicAlertDialog(onDismiss, properties = DialogProperties(scrimAlpha = colors.scrimAlpha)) {
        Column(
            Modifier
                .clip(DialogShape)
                .background(colors.sheet)
                .litEdge(DialogShape, colors.glassEdge, colors.highlight)
                .padding(DialogPadding),
        ) {
            Text(title, AromaTheme.type.section, Modifier.padding(horizontal = TextInset, vertical = Space.s8).semantics { heading() })
            CompositionLocalProvider(LocalGround provides colors.sheet) {
                Box(Modifier.weight(1f, fill = false).padding(bottom = Space.s20)) {
                    if (content != null) {
                        Box(Modifier.padding(top = Space.s8)) { content() }
                    } else if (text != null) {
                        val scroll = Modifier.verticalScroll(rememberScrollState())
                        Text(text, AromaTheme.type.body, scroll.padding(horizontal = TextInset), color = colors.inkSecondary)
                    }
                }
            }
            DialogButtons {
                if (dismissLabel != null) DialogButton(dismissLabel, onDismiss, colors.raised, colors.ink, PressTint)
                val fill = if (destructive) colors.error else colors.button
                val word = if (destructive) colors.sheet else colors.onButton
                DialogButton(confirmLabel, onConfirm, fill, word, PressTintOnButton, confirmEnabled)
            }
        }
    }
}

/** Side by side in halves, or where a word is too long for that one above the other. */
@Composable
private fun DialogButtons(content: @Composable () -> Unit) {
    Layout(content) { buttons, constraints ->
        val gap = BarGap.roundToPx()
        val part = (constraints.maxWidth - gap * (buttons.size - 1)) / buttons.size
        val beside = buttons.all { it.maxIntrinsicWidth(constraints.maxHeight) <= part }
        val width = if (beside) part else constraints.maxWidth
        val placed = buttons.map { it.measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0)) }
        val height = if (beside) placed.maxOf { it.height } else placed.sumOf { it.height } + gap * (placed.size - 1)
        layout(constraints.maxWidth, height) {
            if (beside) {
                placed.forEachIndexed { index, button -> button.placeRelative(index * (part + gap), 0) }
            } else {
                var y = 0
                placed.reversed().forEach { button ->
                    button.placeRelative(0, y)
                    y += button.height + gap
                }
            }
        }
    }
}

@Composable
private fun DialogButton(
    text: String,
    onClick: () -> Unit,
    fill: Color,
    ink: Color,
    press: IndicationNodeFactory,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(interaction)
            .graphicsLayer { alpha = if (enabled) 1f else DISABLED }
            .heightIn(min = DialogButtonHeight)
            .clip(AromaTheme.shapes.round)
            .background(fill)
            .clickable(interaction, press, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s16, vertical = Space.s12),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, AromaTheme.type.button, color = ink, textAlign = TextAlign.Center)
    }
}

private val DialogShape = RoundedCornerShape(34.dp)
private val DialogPadding = Space.s20
private val TextInset = Space.s4
private val DialogButtonHeight = 52.dp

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

internal val AromaColors.scrimAlpha: Float get() = if (isDark) 0.6f else 0.32f
