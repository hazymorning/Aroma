package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hintText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, focusRequester: FocusRequester? = null) {
    val focus = LocalFocusManager.current
    PillField(
        value,
        onValueChange,
        stringResource(R.string.search_recipes_hint),
        icon = R.drawable.ic_search,
        keyboard = KeyboardOptions(imeAction = ImeAction.Search),
        onSubmit = { focus.clearFocus() },
        focusRequester,
        modifier,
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

@Composable
fun AddField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    onAdd: () -> Unit,
    addLabel: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    PillField(
        value,
        onValueChange,
        placeholder,
        icon = R.drawable.ic_add,
        keyboard = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        onSubmit = onAdd,
        focusRequester,
        modifier,
        addLabel,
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
) {
    val colors = AromaTheme.colors
    val text = rememberSyncedText(value, onValueChange)
    val typed = text.field.text
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(ButtonHeight)
                .clip(AromaTheme.shapes.round)
                .background(AromaTheme.tonalFill)
                .padding(start = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(icon, colors.inkSecondary)
        Spacer(Modifier.width(Space.s12))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (typed.isEmpty()) {
                Text(placeholder, AromaTheme.type.body, Modifier.clearAndSetSemantics {}, colors.inkSecondary, maxLines = 1)
            }
            BasicTextField(
                state = text.field,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = AromaTheme.type.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = keyboard,
                onKeyboardAction = text.onKeyboardAction(onSubmit),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { hintText = placeholder }
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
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
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceInBox) {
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
                    FieldEnd.Add -> IconButton(R.drawable.ic_check, addLabel.orEmpty(), onSubmit)
                    FieldEnd.Clear -> IconButton(R.drawable.ic_close, stringResource(R.string.action_clear), { onValueChange("") })
                    FieldEnd.None -> Spacer(Modifier.width(Space.s16))
                }
            }
        }
    }
}

private enum class FieldEnd { Add, Clear, None }
