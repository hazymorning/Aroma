package app.aroma.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.forEachChangeReversed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

/** A field to write in. A line goes around it while somebody writes. */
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
    style: TextStyle = AromaTheme.type.body,
    onSubmit: (() -> Unit)? = null,
) {
    val text = rememberSyncedText(value, onValueChange)
    val interaction = remember { MutableInteractionSource() }
    Labeled(label, supportingText, isError, modifier) {
        BasicTextField(
            state = text.field,
            modifier =
                fieldModifier
                    .then(if (singleLine) Modifier else Modifier.leftByTab())
                    .fillMaxWidth()
                    .named(spokenName),
            enabled = enabled,
            textStyle = style.written(),
            keyboardOptions = keyboardOptions,
            onKeyboardAction = text.onKeyboardAction(onSubmit),
            lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.ink),
            decorator = { FieldBox(text.field, spokenName, placeholder, isError, interaction, style = style, text = it) },
        )
    }
}

/** Written in the type it will stand in on the page. With [onNext] it is for one line, which wraps but has no line breaks. */
@Composable
internal fun PageTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    onNext: (() -> Unit)? = null,
) {
    val text = rememberSyncedText(value, onValueChange)
    val interaction = remember { MutableInteractionSource() }
    BasicTextField(
        state = text.field,
        modifier =
            modifier
                .fillMaxWidth()
                .then(if (onNext != null) Modifier.leftByKeys(text, onNext) else Modifier.leftByTab())
                .named(placeholder),
        inputTransformation = FirstLine.takeIf { onNext != null },
        textStyle = style.written(),
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (onNext != null) ImeAction.Next else ImeAction.Default,
            ),
        onKeyboardAction = text.onKeyboardAction(onNext),
        interactionSource = interaction,
        cursorBrush = SolidColor(AromaTheme.colors.ink),
        decorator = { PageFieldBox(text.field, placeholder, interaction, style, it) },
    )
}

/** Tab leads out of a field. One for several lines would write it down instead. */
@Composable
internal fun Modifier.leftByTab(): Modifier {
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        if (event.key != Key.Tab) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) {
            focus.moveFocus(if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
        }
        true
    }
}

/** Enter and Tab leave a field for one line, also where that line wraps. */
@Composable
internal fun Modifier.leftByKeys(text: SyncedText, onNext: () -> Unit): Modifier =
    leftByTab().onPreviewKeyEvent { event ->
        val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
        if (enter && event.type == KeyEventType.KeyDown) {
            text.send()
            onNext()
        }
        enter
    }

/** Of several lines pasted at once it takes the first one with words. */
internal object FirstLine : InputTransformation {
    override fun TextFieldBuffer.transformInput() =
        changes.forEachChangeReversed { range, _ ->
            val lines = asCharSequence().substring(range.min, range.max).lines()
            if (lines.size > 1) replace(range.min, range.max, lines.firstOrNull(String::isNotBlank).orEmpty())
        }
}

/** A large field to write or paste a whole text in. What belongs to the text stands in it too, at the [foot]. */
@Composable
internal fun TextBox(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    foot: @Composable ColumnScope.() -> Unit = {},
) {
    val text = rememberSyncedText(value, onValueChange)
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().field(interaction, shape = AromaTheme.shapes.card)) {
        BasicTextField(
            state = text.field,
            modifier = Modifier.fillMaxWidth().leftByTab().named(placeholder),
            textStyle = AromaTheme.type.body.written(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.ink),
            decorator = { input ->
                Box(Modifier.heightIn(min = TextBoxHeight).padding(CardPadding)) {
                    if (text.field.text.isEmpty()) Hint(placeholder, AromaTheme.type.body)
                    input()
                }
            },
        )
        foot()
    }
}

@Composable
private fun Hint(text: String, style: TextStyle, modifier: Modifier = Modifier) =
    Text(text, style, modifier.clearAndSetSemantics {}, color = AromaTheme.colors.inkTertiary)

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
    val eye = if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility
    Labeled(label, supportingText, isError, modifier) {
        BasicSecureTextField(
            state = state,
            modifier = Modifier.fillMaxWidth().named(spokenName),
            textStyle = AromaTheme.type.body.written(),
            textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onKeyboardAction = { onDone() },
            interactionSource = interaction,
            cursorBrush = SolidColor(AromaTheme.colors.ink),
            decorator = { text ->
                FieldBox(
                    state,
                    spokenName,
                    placeholder,
                    isError = isError,
                    interaction = interaction,
                    button = {
                        IconButton(
                            eye,
                            stringResource(if (shown) R.string.ai_key_hide else R.string.ai_key_show),
                            { shown = !shown },
                            Modifier.padding(end = Space.s4),
                            tint = AromaTheme.colors.inkSecondary,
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
                modifier = Modifier.padding(bottom = Space.s8).clearAndSetSemantics {},
            )
        }
        field()
        if (note != null) {
            Text(
                note,
                style = AromaTheme.type.bodySmall,
                color = if (isError) colors.error else colors.inkSecondary,
                modifier = Modifier.padding(top = Space.s8),
            )
        }
    }
}

/** A quiet surface to write on, with a line around it while somebody does. */
@Composable
private fun Modifier.field(interaction: InteractionSource, isError: Boolean = false, shape: Shape = AromaTheme.shapes.field): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    return field(focused, isError, shape)
}

@Composable
internal fun Modifier.field(focused: Boolean, isError: Boolean = false, shape: Shape = AromaTheme.shapes.round): Modifier {
    val colors = AromaTheme.colors
    val ring = if (isError) colors.error else colors.ink
    val shown by animateFloatAsState(if (focused || isError) 1f else 0f, Motion.edge(), label = "fieldRing")
    return surface(shape, lit = { 1f - shown }).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val line = Stroke(FieldRing.toPx() * 2)
        onDrawWithContent {
            drawContent()
            if (shown > 0f) drawOutline(outline, ring, alpha = shown, style = line)
        }
    }
}

@Composable
private fun FieldBox(
    state: TextFieldState,
    spokenName: String?,
    placeholder: String?,
    isError: Boolean,
    interaction: InteractionSource,
    button: (@Composable () -> Unit)? = null,
    style: TextStyle = AromaTheme.type.body,
    text: @Composable () -> Unit,
) {
    Row(
        Modifier.field(interaction, isError).heightIn(min = FieldHeight).padding(start = FieldPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).padding(vertical = Space.s12), propagateMinConstraints = true) {
            if (placeholder != null && state.text.isEmpty()) {
                // As the name of the field it is read out already.
                if (placeholder == spokenName) {
                    Hint(placeholder, style)
                } else {
                    Text(placeholder, style, color = AromaTheme.colors.inkTertiary)
                }
            }
            text()
        }
        if (button != null) button() else Spacer(Modifier.width(FieldPadding))
    }
}

/** Without a surface of its own: the words stand on the page as they will later. */
@Composable
private fun PageFieldBox(
    state: TextFieldState,
    placeholder: String,
    interaction: InteractionSource,
    style: TextStyle,
    text: @Composable () -> Unit,
) {
    val colors = AromaTheme.colors
    val focused by interaction.collectIsFocusedAsState()
    val strong by animateFloatAsState(if (focused) 1f else 0f, Motion.edge(), label = "fieldLine")
    Box(
        Modifier
            .drawBehind {
                val stroke = lerp(HairLine, FieldRing, strong).toPx()
                drawRect(lerp(colors.line, colors.ink, strong), Offset(0f, size.height - stroke), Size(size.width, stroke))
            }.padding(vertical = Space.s12),
        propagateMinConstraints = true,
    ) {
        if (state.text.isEmpty()) Hint(placeholder, style)
        text()
    }
}

@Composable
@ReadOnlyComposable
private fun TextStyle.written(): TextStyle = copy(color = color.takeOrElse { AromaTheme.colors.ink })

internal fun Modifier.named(name: String?): Modifier = if (name != null) semantics { hintText = name } else this

private val FieldHeight = 54.dp
private val FieldPadding = 18.dp
private val FieldRing = 1.5.dp
private val TextBoxHeight = 128.dp
