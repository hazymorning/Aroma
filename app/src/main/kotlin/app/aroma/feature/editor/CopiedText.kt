package app.aroma.feature.editor

import android.content.ClipDescription
import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassifier
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Clipboard text as known from its description alone; [at] is wall-clock time. */
data class Copied(val isLink: Boolean, val at: Long)

/** Rechecks the clipboard on window focus, since Android only exposes it to the focused app. */
@Composable
fun WatchClipboard(onChange: (Copied?) -> Unit) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val focused = LocalWindowInfo.current.isWindowFocused
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(focused) {
        if (focused) change(clipboard.copied(context))
    }
}

/** The clip's text, read when the user asks to paste. */
suspend fun Clipboard.copiedText(context: Context): String? =
    withContext(Dispatchers.IO) {
        getClipEntry()
            ?.clipData
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
    }

/**
 * Uses only the description on Android 12+, which notifies the user of content reads but classifies links itself.
 * Sensitive clips such as passwords are skipped.
 */
private suspend fun Clipboard.copied(context: Context): Copied? {
    val description = nativeClipboard.primaryClipDescription ?: return null
    if (!description.hasMimeType("text/*") || description.extras?.getBoolean(IS_SENSITIVE) == true) return null
    val isLink =
        when {
            description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST) -> true
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> description.isLink()
            else -> copiedText(context)?.let(::findLink) != null
        }
    return Copied(isLink, description.timestamp)
}

@RequiresApi(Build.VERSION_CODES.S)
private fun ClipDescription.isLink(): Boolean =
    classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE && getConfidenceScore(TextClassifier.TYPE_URL) >= LINK_CONFIDENCE

/** Minimum URL confidence: more likely than not. */
private const val LINK_CONFIDENCE = 0.5f

/** [ClipDescription.EXTRA_IS_SENSITIVE] is API 33+, but apps set this extra on every version. */
private const val IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
