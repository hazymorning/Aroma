package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Space

private val SearchFieldHeight: Dp = 48.dp

/**
 * Search or quick-entry field; shows [trailing], or else a clear button while there is text. Esc clears the text
 * first, and only once it is empty goes back.
 */
@Composable
fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIcon: Int = R.drawable.ic_search,
    imeAction: ImeAction = ImeAction.Search,
    onSubmit: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = AromaTheme.colors
    val focusManager = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(SearchFieldHeight)
                .clip(AromaTheme.shapes.round)
                .background(AromaTheme.tonalFill)
                .padding(start = Space.s16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(leadingIcon), contentDescription = null, tint = colors.inkSecondary, modifier = Modifier.size(Glyph.control))
        Spacer(Modifier.width(Space.s12))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = AromaTheme.type.body, color = colors.inkSecondary, maxLines = 1)
            BasicTextField(
                state = rememberSyncedTextFieldState(value, onValueChange),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = AromaTheme.type.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = imeAction),
                interactionSource = interaction,
                onKeyboardAction = {
                    onSubmit?.invoke()
                    if (imeAction == ImeAction.Search) focusManager.clearFocus()
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                        .onKeyEvent { event ->
                            if (event.key != Key.Escape || value.isEmpty()) return@onKeyEvent false
                            if (event.type == KeyEventType.KeyDown) onValueChange("")
                            true
                        },
            )
        }
        // The in-box fill sets buttons off from the field's own fill.
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceInBox) {
            // Keeps the last trailing button so it can fade out after the caller drops it.
            val own = remember { LastButton() }
            if (trailing != null) own.content = trailing
            val end =
                when {
                    trailing != null -> FieldEnd.Own
                    value.isNotEmpty() -> FieldEnd.Clear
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
                    FieldEnd.Own -> {
                        own.content?.invoke()
                    }

                    FieldEnd.Clear -> {
                        IconButton(
                            R.drawable.ic_close,
                            stringResource(R.string.action_clear),
                            onClick = { onValueChange("") },
                        )
                    }

                    FieldEnd.None -> {
                        Spacer(Modifier.width(Space.s16))
                    }
                }
            }
        }
    }
}

private enum class FieldEnd { Own, Clear, None }

private class LastButton {
    var content: (@Composable () -> Unit)? = null
}
