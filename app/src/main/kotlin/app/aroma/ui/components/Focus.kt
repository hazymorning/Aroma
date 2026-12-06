package app.aroma.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

/** Retries each frame, since a new field attaches a frame or two late. Returns whether it got focus. */
suspend fun FocusRequester.requestWhenAttached(frames: Int = FOCUS_FRAMES): Boolean {
    repeat(frames) {
        withFrameNanos {}
        val taken =
            try {
                requestFocus(FocusDirection.Enter)
            } catch (_: IllegalStateException) {
                // Not attached yet.
                false
            }
        if (taken) return true
    }
    return false
}

private const val FOCUS_FRAMES = 10
