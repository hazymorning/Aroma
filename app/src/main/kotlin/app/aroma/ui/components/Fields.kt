package app.aroma.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

/** Borderless fields on the local tonal fill; the focused field darkens to the pressed fill. */
@Composable
fun aromaFieldColors(): TextFieldColors {
    val colors = AromaTheme.colors
    val fill = AromaTheme.tonalFill
    return OutlinedTextFieldDefaults.colors(
        focusedContainerColor = colors.surfacePressed,
        unfocusedContainerColor = fill,
        disabledContainerColor = fill,
        errorContainerColor = fill,
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent,
        cursorColor = colors.accent,
        errorCursorColor = colors.error,
        focusedTextColor = colors.ink,
        unfocusedTextColor = colors.ink,
        focusedPlaceholderColor = colors.inkSecondary,
        unfocusedPlaceholderColor = colors.inkSecondary,
        focusedTrailingIconColor = colors.inkSecondary,
        unfocusedTrailingIconColor = colors.inkSecondary,
        focusedSupportingTextColor = colors.inkSecondary,
        unfocusedSupportingTextColor = colors.inkSecondary,
    )
}

/** Label above the field, aligned with its text, instead of Material's notched label. */
@Composable
private fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AromaTheme.type.label,
        color = AromaTheme.colors.inkSecondary,
        // The field itself carries the label for TalkBack, so it is not read twice.
        modifier = modifier.padding(start = FieldInset, end = FieldInset, bottom = Space.s8).clearAndSetSemantics {},
    )
}

/** Help or error text under a field. */
@Composable
private fun FieldNote(text: String, isError: Boolean) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = if (isError) AromaTheme.colors.error else AromaTheme.colors.inkSecondary,
        modifier = Modifier.padding(start = FieldInset, end = FieldInset, top = Space.s8),
    )
}

/** Horizontal inset of a field's text, label and notes; notes placed outside a field use it too. */
val FieldInset = Space.s16

/** Padding of a multi-line field. */
private val FieldPadding = PaddingValues(horizontal = FieldInset, vertical = Space.s12)

/** Min vertical padding; a single-line field grows past 48 dp only when large text needs it. */
private val SingleLineRoom = Space.s4

private fun fieldPadding(singleLine: Boolean): PaddingValues =
    if (singleLine) PaddingValues(horizontal = FieldInset, vertical = SingleLineRoom) else FieldPadding

/** Measures the line, since Android scales large text less than its line height suggests. */
@Composable
private fun singleLineFieldHeight(): Dp {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val style = AromaTheme.type.body
    val density = LocalDensity.current
    val line =
        remember(measurer, style, density) {
            with(density) {
                measurer
                    .measure("H", style)
                    .size.height
                    .toDp()
            }
        }
    return maxOf(ButtonHeight, line + SingleLineRoom * 2)
}

/** Insets the button by half the field's growth past 48 dp, keeping the space around it even. */
@Composable
private fun FieldButton(icon: @Composable () -> Unit) {
    val grown = (singleLineFieldHeight() - TouchTarget) / 2
    Box(Modifier.padding(end = grown.coerceAtLeast(0.dp))) {
        CompositionLocalProvider(LocalTonalFill provides AromaTheme.colors.surfaceInBox) { icon() }
    }
}

/** Min height of a multi-line field. */
private val MultiLineFieldHeight = 112.dp

/** [fieldModifier] applies to the field itself, e.g. for focus and autofill semantics. */
@Composable
fun LabeledTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String?,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = aromaFieldColors()
    Column(modifier) {
        if (label != null) FieldLabel(label)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier =
                fieldModifier
                    .fillMaxWidth()
                    .heightIn(min = if (singleLine) ButtonHeight else MultiLineFieldHeight)
                    .semantics { if (label != null) hintText = label },
            enabled = enabled,
            textStyle = AromaTheme.type.body.copy(color = AromaTheme.colors.ink),
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            singleLine = singleLine,
            minLines = minLines,
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.accent),
            decorationBox = { inner ->
                OutlinedTextFieldDefaults.DecorationBox(
                    value = value,
                    innerTextField = inner,
                    enabled = enabled,
                    singleLine = singleLine,
                    visualTransformation = VisualTransformation.None,
                    interactionSource = interaction,
                    isError = isError,
                    placeholder = placeholder?.let { { Text(it, style = AromaTheme.type.body) } },
                    trailingIcon =
                        trailingIcon?.let { icon ->
                            {
                                if (singleLine) {
                                    FieldButton(icon)
                                } else {
                                    CompositionLocalProvider(LocalTonalFill provides AromaTheme.colors.surfaceInBox) { icon() }
                                }
                            }
                        },
                    colors = colors,
                    contentPadding = fieldPadding(singleLine),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled = enabled,
                            isError = isError,
                            interactionSource = interaction,
                            colors = colors,
                            shape = if (singleLine) AromaTheme.shapes.round else AromaTheme.shapes.box,
                            focusedBorderThickness = 0.dp,
                            unfocusedBorderThickness = 0.dp,
                        )
                    },
                )
            },
        )
        if (supportingText != null) FieldNote(supportingText, isError)
    }
}

/** [LabeledTextField] for passwords and tokens. */
@Composable
fun LabeledSecureTextField(
    state: TextFieldState,
    label: String?,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    textObfuscationMode: TextObfuscationMode = TextObfuscationMode.RevealLastTyped,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = aromaFieldColors()
    Column(modifier) {
        if (label != null) FieldLabel(label)
        BasicSecureTextField(
            state = state,
            modifier =
                fieldModifier
                    .fillMaxWidth()
                    .heightIn(min = ButtonHeight)
                    .semantics { if (label != null) hintText = label },
            onKeyboardAction = onKeyboardAction,
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.accent),
            textStyle = AromaTheme.type.body.copy(color = AromaTheme.colors.ink),
            textObfuscationMode = textObfuscationMode,
            keyboardOptions = keyboardOptions,
            decorator =
                OutlinedTextFieldDefaults.decorator(
                    state = state,
                    enabled = true,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    outputTransformation = null,
                    interactionSource = interaction,
                    labelPosition = TextFieldLabelPosition.Attached(),
                    placeholder = placeholder?.let { { Text(it, style = AromaTheme.type.body) } },
                    trailingIcon = trailingIcon?.let { icon -> { FieldButton(icon) } },
                    isError = isError,
                    colors = colors,
                    contentPadding = fieldPadding(singleLine = true),
                    container = {
                        OutlinedTextFieldDefaults.Container(
                            enabled = true,
                            isError = isError,
                            interactionSource = interaction,
                            colors = colors,
                            shape = AromaTheme.shapes.round,
                            focusedBorderThickness = 0.dp,
                            unfocusedBorderThickness = 0.dp,
                        )
                    },
                ),
        )
        if (supportingText != null) FieldNote(supportingText, isError)
    }
}
