package app.aroma.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

@Composable
fun LabeledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String?,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    spokenName: String? = label ?: placeholder,
    onSubmit: (() -> Unit)? = null,
) {
    val text = rememberSyncedText(value, onValueChange)
    val interaction = remember { MutableInteractionSource() }
    Labeled(label, supportingText, isError, modifier) {
        BasicTextField(
            state = text.field,
            modifier =
                fieldModifier
                    .fillMaxWidth()
                    .heightIn(min = if (singleLine) ButtonHeight else MultiLineFieldHeight)
                    .named(spokenName),
            enabled = enabled,
            textStyle = fieldText(),
            keyboardOptions = keyboardOptions,
            onKeyboardAction = text.onKeyboardAction(onSubmit),
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.accent),
            decorator = { FieldBox(text.field, spokenName, placeholder, singleLine, isError, interaction, text = it) },
        )
    }
}

@Composable
fun LabeledSecureTextField(
    state: TextFieldState,
    label: String?,
    supportingText: String?,
    isError: Boolean,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
) {
    var shown by remember(state) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val spokenName = label ?: placeholder
    Labeled(label, supportingText, isError, modifier) {
        BasicSecureTextField(
            state = state,
            modifier = Modifier.fillMaxWidth().heightIn(min = ButtonHeight).named(spokenName),
            textStyle = fieldText(),
            textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onKeyboardAction = { onDone() },
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.accent),
            decorator = { text ->
                FieldBox(
                    state,
                    spokenName,
                    placeholder,
                    singleLine = true,
                    isError = isError,
                    interaction = interaction,
                    button = {
                        IconButton(
                            if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                            stringResource(if (shown) R.string.ai_key_hide else R.string.ai_key_show),
                            { shown = !shown },
                        )
                    },
                    text = text,
                )
            },
        )
    }
}

@Composable
private fun Labeled(
    label: String?,
    note: String?,
    isError: Boolean,
    modifier: Modifier = Modifier,
    field: @Composable () -> Unit,
) {
    val colors = AromaTheme.colors
    Column(modifier) {
        if (label != null) {
            Text(
                label,
                style = AromaTheme.type.label,
                color = colors.inkSecondary,
                modifier = Modifier.padding(start = FieldInset, end = FieldInset, bottom = Space.s8).clearAndSetSemantics {},
            )
        }
        field()
        if (note != null) {
            Text(
                note,
                style = AromaTheme.type.bodySmall,
                color = if (isError) colors.error else colors.inkSecondary,
                modifier = Modifier.padding(start = FieldInset, end = FieldInset, top = Space.s8),
            )
        }
    }
}

@Composable
private fun FieldBox(
    state: TextFieldState,
    spokenName: String?,
    placeholder: String?,
    singleLine: Boolean,
    isError: Boolean,
    interaction: InteractionSource,
    button: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
) {
    val colors = AromaTheme.colors
    val focused by interaction.collectIsFocusedAsState()
    val lit = focused && !isError
    val fill by animateColorAsState(if (lit) colors.surfacePressed else AromaTheme.tonalFill, Motion.edge(), label = "field")
    Row(
        Modifier
            .background(fill, if (singleLine) AromaTheme.shapes.round else AromaTheme.shapes.box)
            .then(if (button != null) Modifier.height(IntrinsicSize.Min) else Modifier),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        Box(
            Modifier
                .weight(1f)
                .padding(vertical = if (singleLine) Space.s4 else Space.s12)
                .padding(start = FieldInset, end = if (button != null) Space.s4 else FieldInset),
            propagateMinConstraints = true,
        ) {
            if (placeholder != null && state.text.isEmpty()) {
                Text(
                    placeholder,
                    style = AromaTheme.type.body,
                    color = colors.inkSecondary,
                    modifier = if (placeholder == spokenName) Modifier.clearAndSetSemantics {} else Modifier,
                )
            }
            text()
        }
        if (button != null) {
            Box(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalTonalFill provides colors.surfaceInBox) { button() }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun fieldText(): TextStyle = AromaTheme.type.body.copy(color = AromaTheme.colors.ink)

internal fun Modifier.named(name: String?): Modifier = if (name != null) semantics { hintText = name } else this

val FieldInset = Space.s16

private val MultiLineFieldHeight = 112.dp
