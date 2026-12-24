package app.aroma.feature.settings

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.ai.ServerReading
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncStatus
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class MealieWork { Connecting, Disconnecting }

/** Without an account, a form asks for the address first, and for the sign-in once a [server] was found there. */
data class MealieUiState(
    val status: SyncStatus = SyncStatus(),
    val reading: ServerReading = ServerReading(),
    val address: String = "",
    val server: FoundServer? = null,
    val username: String = "",
    val useToken: Boolean = false,
    val work: MealieWork? = null,
    val error: AromaError? = null,
)

/** Passwords and tokens only go to the server, never into the state, which Android may write to the phone's storage. */
class MealieViewModel(private val sync: ServerSync, private val imports: ServerImports, saved: SavedStateHandle) :
    AromaViewModel<Nothing>() {
    private val address = saved.getMutableStateFlow("address", "")
    private val username = saved.getMutableStateFlow("username", "")
    private val form = MutableStateFlow(MealieUiState())

    val state: StateFlow<MealieUiState> =
        combine(sync.status, imports.reading, address, username, form) { status, reading, address, username, form ->
            form.copy(status = status, reading = reading, address = address, username = username)
        }.whileShown(MealieUiState())

    fun setAddress(text: String) = type(address, text)

    fun setUsername(text: String) = type(username, text)

    private fun type(field: MutableStateFlow<String>, text: String) {
        field.value = text
        form.update { it.copy(error = null) }
    }

    fun find(movingFrom: String? = null) =
        start(MealieWork.Connecting) {
            val server = sync.find(address.value).copy(movingFrom = movingFrom)
            form.update { it.copy(server = server, useToken = !server.passwordSignIn) }
        }

    fun changeServer() = form.update { it.copy(server = null, error = null) }

    fun toggleToken() = form.update { it.copy(useToken = !it.useToken, error = null) }

    /** The [secret] is a token or the password, whichever the form asks for. */
    fun connect(secret: String) =
        start(MealieWork.Connecting) {
            val filled = form.value
            val server = filled.server ?: return@start
            if (filled.useToken) sync.connectWithToken(server, secret) else sync.connect(server, username.value, secret)
            address.value = ""
            username.value = ""
            form.update { it.copy(server = null) }
        }

    fun syncNow() = sync.syncNow()

    fun stop() = sync.stop()

    fun setPhotosOffline(offline: Boolean) = change { sync.setPhotosOffline(offline) }

    fun setReadLinks(read: Boolean) = change { imports.setReadLinks(read) }

    fun disconnect(data: AfterDisconnect) = start(MealieWork.Disconnecting) { sync.disconnect(data) }

    /** One thing at a time. What goes wrong stands on the page, beside what was asked for. */
    private fun start(work: MealieWork, block: suspend () -> Unit) {
        if (form.value.work != null) return
        form.update { it.copy(work = work, error = null) }
        viewModelScope.launch {
            attempt { block() }.onError { error -> form.update { it.copy(error = error) } }
            form.update { it.copy(work = null) }
        }
    }
}
