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
import androidx.compose.ui.platform.nativeClipboardManager
import app.aroma.core.format.findLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Copied(val isLink: Boolean, val at: Long)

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
 * What was copied is not read before the cook pastes it, as Android tells them whenever an app reads it. Only before
 * Android 12 there is no other way to know a link. Passwords are never offered.
 */
private suspend fun Clipboard.copied(context: Context): Copied? {
    val description = nativeClipboardManager.primaryClipDescription ?: return null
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

private const val LINK_CONFIDENCE = 0.5f

private const val IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
