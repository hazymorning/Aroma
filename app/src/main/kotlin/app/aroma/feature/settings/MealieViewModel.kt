package app.aroma.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncStatus
import app.aroma.data.toAromaError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Sync status plus the connect form, which finds the server by address before signing in. */
data class MealieUiState(
    val status: SyncStatus = SyncStatus(),
    val reading: ServerReading = ServerReading(),
    val address: String = "",
    val server: FoundServer? = null,
    val username: String = "",
    val useToken: Boolean = false,
    val working: Boolean = false,
    val error: AromaError? = null,
)

/** Passwords and tokens go straight to sign-in and never into state, which Android may write to disk. */
class MealieViewModel(private val sync: ServerSync, private val imports: ServerImports) : ViewModel() {
    private val form = MutableStateFlow(MealieUiState())

    val state: StateFlow<MealieUiState> =
        combine(sync.status, imports.reading, form) { status, reading, form -> form.copy(status = status, reading = reading) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MealieUiState())

    fun setAddress(text: String) = form.update { it.copy(address = text, error = null) }

    fun setUsername(text: String) = form.update { it.copy(username = text, error = null) }

    fun find() =
        work {
            val server = sync.find(form.value.address)
            form.update { it.copy(server = server, useToken = !server.passwordSignIn) }
        }

    fun changeServer() = form.update { it.copy(server = null, error = null) }

    fun toggleToken() = form.update { it.copy(useToken = !it.useToken, error = null) }

    fun connect(password: String) =
        work {
            val server = form.value.server ?: return@work
            sync.connect(server, form.value.username, password)
            form.value = MealieUiState()
        }

    fun connectWithToken(token: String) =
        work {
            val server = form.value.server ?: return@work
            sync.connectWithToken(server, token)
            form.value = MealieUiState()
        }

    fun syncNow() = sync.syncNow()

    fun stop() = sync.stop()

    fun setPhotosOffline(offline: Boolean) = viewModelScope.launch { attempt { sync.setPhotosOffline(offline) } }

    fun setReadLinks(read: Boolean) = viewModelScope.launch { imports.setReadLinks(read) }

    fun disconnect(data: AfterDisconnect) = work { sync.disconnect(data) }

    /** Ignored while busy; any error shows under the form. */
    private fun work(block: suspend () -> Unit) {
        if (form.value.working) return
        form.update { it.copy(working = true, error = null) }
        viewModelScope.launch {
            val error = attempt { block() }.exceptionOrNull()?.toAromaError()
            form.update { it.copy(working = false, error = error) }
        }
    }
}
