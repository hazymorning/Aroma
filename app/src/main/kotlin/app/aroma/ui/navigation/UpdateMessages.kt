package app.aroma.ui.navigation

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.flowWithLifecycle
import app.aroma.R
import app.aroma.data.update.UpdateMessage
import app.aroma.data.update.Updates

/** The installer opens only while Aroma is in front, never over another app. */
@Composable
internal fun UpdateMessages(updates: Updates, snackbar: SnackbarHostState) {
    val messages = rememberMessages(snackbar)
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    EventEffect(remember(updates, lifecycle) { updates.messages.flowWithLifecycle(lifecycle) }) { message ->
        when (message) {
            is UpdateMessage.Found -> {
                messages.offer(resources.getString(R.string.update_found, message.update.version), R.string.settings_updates_install) {
                    updates.install(message.update)
                }
            }

            is UpdateMessage.Install -> {
                messages.opening { context.openInstaller(message.apk) }
            }

            is UpdateMessage.NotDownloaded -> {
                val text =
                    if (message.deviceFull) {
                        resources.getString(R.string.error_full_title)
                    } else {
                        resources.getString(R.string.update_not_downloaded, message.update.version)
                    }
                messages.offer(text, R.string.action_retry) { updates.install(message.update) }
            }

            UpdateMessage.NotAroma -> {
                messages.show(R.string.update_not_aroma)
            }
        }
    }
}
