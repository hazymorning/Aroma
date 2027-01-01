package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    placeholder: String = stringResource(R.string.search_recipes_hint),
    trailing: (@Composable () -> Unit)? = null,
) {
    val focus = LocalFocusManager.current
    PillField(
        value,
        onValueChange,
        placeholder,
        icon = R.drawable.ic_search,
        keyboard = KeyboardOptions(imeAction = ImeAction.Search),
        onSubmit = { focus.clearFocus() },
        focusRequester,
        modifier,
        shortPlaceholder = stringResource(R.string.search_recipes_hint),
        trailing = trailing,
    )
}

/** Another search shows what it finds from the first recipe on. */
@Composable
internal fun rememberSearchResults(query: String): LazyListState {
    val list = rememberLazyListState()
    var shown by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query == shown) return@LaunchedEffect
        shown = query
        list.scrollToItem(0)
    }
    return list
}

/** Where it floats over a page it is of [glass]. */
@Composable
fun AddField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onAdd: () -> Unit,
    addLabel: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    @DrawableRes icon: Int = R.drawable.ic_add,
    glass: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    PillField(
        value,
        onValueChange,
        placeholder,
        icon,
        keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onSubmit = onAdd,
        focusRequester,
        modifier,
        addLabel,
        glass = glass,
        trailing = trailing,
    )
}

@Composable
private fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    @DrawableRes icon: Int,
    keyboard: KeyboardOptions,
    onSubmit: () -> Unit,
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    addLabel: String? = null,
    shortPlaceholder: String = placeholder,
    glass: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val text = rememberSyncedText(value, onValueChange)
    val typed = text.field.text
    var focused by remember { mutableStateOf(false) }
    val focus = focusRequester ?: remember { FocusRequester() }
    val softKeyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(if (glass) GlassFieldHeight else PillFieldHeight)
                .then(if (glass) Modifier.layeredShadow(AromaTheme.shadows.button, CircleShape).glass() else Modifier.field(focused))
                .pointerInput(focus) {
                    detectTapGestures {
                        focus.requestFocus()
                        softKeyboard?.show()
                    }
                }.onFocusChanged { focused = it.hasFocus }
                .padding(start = Space.s20),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(icon, colors.inkSecondary)
        Spacer(Modifier.width(Space.s12))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (typed.isEmpty()) Placeholder(placeholder, shortPlaceholder)
            BasicTextField(
                state = text.field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = AromaTheme.type.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.ink),
                keyboardOptions = keyboard,
                onKeyboardAction = text.onKeyboardAction(onSubmit),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { hintText = placeholder }
                        .focusRequester(focus)
                        .onKeyEvent { event ->
                            if (event.key != Key.Escape || typed.isEmpty()) return@onKeyEvent false
                            if (event.type == KeyEventType.KeyDown) onValueChange("")
                            true
                        },
            )
        }
        val end =
            when {
                addLabel != null && typed.isNotBlank() -> FieldEnd.Add
                typed.isNotEmpty() -> FieldEnd.Clear
                else -> FieldEnd.None
            }
        AnimatedContent(
            targetState = end,
            transitionSpec = {
                fadeIn(Motion.edge()) togetherWith fadeOut(Motion.edge()) using
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            contentAlignment = Alignment.CenterEnd,
            label = "fieldEnd",
        ) { shown ->
            when (shown) {
                FieldEnd.Add -> {
                    IconButton(R.drawable.ic_check, addLabel.orEmpty(), onSubmit, Modifier.padding(end = Space.s4), IconButtonPlace.Field)
                }

                FieldEnd.Clear -> {
                    IconButton(
                        R.drawable.ic_close,
                        stringResource(R.string.action_clear),
                        { onValueChange("") },
                        tint = colors.inkSecondary,
                    )
                }

                FieldEnd.None -> {
                    Spacer(Modifier.width(if (trailing != null) 0.dp else Space.s20))
                }
            }
        }
        if (trailing != null && end == FieldEnd.None) Box(Modifier.padding(end = if (glass) Space.s8 else Space.s4)) { trailing() }
    }
}

/** Where the whole [text] doesn't fit on the line, the [short] one stands in for it. */
@Composable
private fun Placeholder(text: String, short: String) {
    BoxWithConstraints(Modifier.clearAndSetSemantics {}) {
        val style = AromaTheme.type.body
        val measurer = rememberTextMeasurer()
        val room = constraints.maxWidth
        val fits = remember(text, style, measurer, room) { measurer.measure(text, style, softWrap = false).size.width <= room }
        Text(if (fits) text else short, style, color = AromaTheme.colors.inkSecondary, maxLines = 1)
    }
}

private val PillFieldHeight = 54.dp
private val GlassFieldHeight = 58.dp

private enum class FieldEnd { Add, Clear, None }
