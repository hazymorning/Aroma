package app.aroma.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

suspend fun FocusRequester.requestWhenAttached() {
    repeat(FOCUS_FRAMES) {
        withFrameNanos {}
        if (requestFocus(FocusDirection.Enter)) return
    }
}

private const val FOCUS_FRAMES = 10
