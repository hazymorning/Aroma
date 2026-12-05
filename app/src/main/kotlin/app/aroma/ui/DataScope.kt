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
 * Scopes view models in [content] to one data [generation] and clears them once it leaves for good.
 * Navigation keeps view models per activity, so screens of deleted data would otherwise live on unseen.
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

/** Per-generation view model stores that survive configuration changes. */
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
