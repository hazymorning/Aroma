package app.aroma.ui.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import app.aroma.checkNotificationPermission
import app.aroma.filesAuthority
import java.io.File

fun Context.share(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

/** A recipe's source comes from imports and the sync, and any other kind of link could start an app. */
fun Context.openWebPage(url: String) {
    val uri = url.toUri().normalizeScheme()
    if (uri.scheme != "http" && uri.scheme != "https") return
    runCatching {
        CustomTabsIntent
            .Builder()
            .setShowTitle(true)
            .build()
            .launchUrl(this, uri)
    }.recoverCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

fun Context.openInstaller(apk: File) {
    val uri = FileProvider.getUriForFile(this, filesAuthority, apk)
    startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}

@Composable
fun rememberNotificationPermissionRequest(): () -> Boolean {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return remember(context, launcher) {
        {
            val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !context.checkNotificationPermission()
            if (needsPermission) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            needsPermission
        }
    }
}
