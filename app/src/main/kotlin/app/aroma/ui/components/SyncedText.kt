package app.aroma.ui.components

import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow

/** Of several lines typed or pasted, a field for [oneLine] keeps the first. */
@Composable
fun rememberSyncedText(value: String, onValueChange: (String) -> Unit, oneLine: Boolean = false): SyncedText {
    val text = remember { SyncedText(value, oneLine) }
    SideEffect { text.onChange = onValueChange }
    LaunchedEffect(text) { snapshotFlow { text.field.text }.collect { text.send() } }
    LaunchedEffect(text, value) { text.take(value) }
    return text
}

class SyncedText internal constructor(value: String, private val oneLine: Boolean = false) {
    val field = TextFieldState(value)

    internal var onChange: (String) -> Unit = {}
    private var last = value
    private val sent = mutableSetOf<String>()

    internal fun send() {
        val text = field.text.toString()
        if (text == last) return
        last = text
        sent += text
        onChange(text)
        val first = text.lineSequence().first()
        if (oneLine && first != text) show(first)
    }

    internal fun take(value: String) {
        if (value != last && value in sent) return
        if (value == last) sent.clear() else show(value)
    }

    private fun show(value: String) {
        sent.clear()
        last = value
        field.setTextAndPlaceCursorAtEnd(value)
    }

    fun onKeyboardAction(action: (() -> Unit)?): KeyboardActionHandler? =
        if (action == null) {
            null
        } else {
            KeyboardActionHandler {
                send()
                action()
            }
        }
}
