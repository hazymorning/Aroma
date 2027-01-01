package app.aroma.ui.navigation

import android.content.ActivityNotFoundException
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalResources
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.ui.components.titleRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

@Stable
class Messages(private val snackbar: SnackbarHostState, private val resources: Resources, private val scope: CoroutineScope) {
    fun show(text: String, duration: SnackbarDuration = SnackbarDuration.Short) {
        scope.launch { snackbar.showSnackbar(text, duration = duration) }
    }

    fun show(
        @StringRes text: Int,
    ) = show(resources.getString(text))

    fun show(error: AromaError) = show(error.titleRes())

    /** Android's file chooser, its settings pages and the installer can be switched off. */
    fun opening(open: () -> Unit) =
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            show(R.string.error_no_app)
        }

    fun addedToList(list: String) = show(resources.getString(R.string.recipe_added_to_list, list))

    fun weekAdded(recipes: Int, list: String) = show(resources.getQuantityString(R.plurals.plan_week_added, recipes, recipes, list))

    fun offerUndo(
        @StringRes text: Int,
        undo: () -> Unit,
    ) = offerUndo(resources.getString(text), undo = undo)

    /** Of things removed one after another, only the last can be undone, so its message takes the place of the one before. */
    fun offerUndo(text: String, duration: SnackbarDuration = SnackbarDuration.Long, replacing: Boolean = false, undo: () -> Unit) {
        if (replacing) snackbar.currentSnackbarData?.dismiss()
        offer(text, R.string.action_undo, duration, undo)
    }

    fun offer(
        text: String,
        @StringRes action: Int,
        duration: SnackbarDuration = SnackbarDuration.Long,
        act: () -> Unit,
    ) {
        scope.launch {
            val answer = snackbar.showSnackbar(text, actionLabel = resources.getString(action), duration = duration)
            if (answer == SnackbarResult.ActionPerformed) act()
        }
    }
}

@Composable
fun rememberMessages(snackbar: SnackbarHostState): Messages {
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    return remember(snackbar, resources, scope) { Messages(snackbar, resources, scope) }
}

@Composable
fun <T> EventEffect(events: Flow<T>, onEvent: (T) -> Unit) {
    val handle by rememberUpdatedState(onEvent)
    LaunchedEffect(events) { events.collect { handle(it) } }
}
