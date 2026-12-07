package app.aroma.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.aroma.AppContainer
import app.aroma.appContainer

@Composable
fun appContainer(): AppContainer = LocalContext.current.appContainer

@Composable
inline fun <reified VM : ViewModel> aromaViewModel(key: String? = null, crossinline create: AppContainer.(SavedStateHandle) -> VM): VM {
    val container = appContainer()
    return viewModel(key = key) { container.create(createSavedStateHandle()) }
}
