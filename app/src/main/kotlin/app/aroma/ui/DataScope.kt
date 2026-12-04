package app.aroma.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel

/**
 * Keeps the view models made within [content] for the one [generation] of the phone's data, and
 * clears them once [content] leaves for good. Navigation keeps its screens' view models with the
 * activity, so without this the screens of data that was deleted would live on unseen. A rotation
 * or a change of language keeps them, as the activity does.
 */
@Composable
internal fun DataScope(generation: Int, scopes: DataScopes = viewModel { DataScopes() }, content: @Composable () -> Unit) {
    val owner = remember(scopes, generation) { scopes.owner(generation) }
    val activity = LocalActivity.current
    DisposableEffect(scopes, generation) {
        onDispose { if (activity?.isChangingConfigurations != true) scopes.end(generation) }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

/** The view models of each generation of data shown, kept with the activity through configuration changes. */
internal class DataScopes : ViewModel() {
    private val stores = mutableMapOf<Int, ViewModelStore>()

    fun owner(generation: Int): ViewModelStoreOwner {
        val store = stores.getOrPut(generation) { ViewModelStore() }
        return object : ViewModelStoreOwner {
            override val viewModelStore = store
        }
    }

    fun end(generation: Int) {
        stores.remove(generation)?.clear()
    }

    override fun onCleared() {
        stores.values.forEach(ViewModelStore::clear)
        stores.clear()
    }
}
