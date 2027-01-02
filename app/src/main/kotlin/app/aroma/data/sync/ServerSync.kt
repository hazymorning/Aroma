package app.aroma.data.sync

import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** [inTheClear] if anyone on the way there could read the password, as the server is not at home and has no https. */
data class FoundServer(
    val address: String,
    val version: String,
    val passwordSignIn: Boolean,
    val inTheClear: Boolean = false,
)

data class SyncAccount(val address: String, val user: String, val version: String)

enum class SyncFailure {
    /** No answer, or not from a Mealie server. */
    Unreachable,

    /** The server no longer accepts the sign-in. */
    SignedOut,

    ServerError,

    /** All is synced except for something the server did not accept or that is too long for the phone. */
    Refused,

    DeviceFull,
}

data class SyncStatus(
    val account: SyncAccount? = null,
    val running: Boolean = false,
    val lastSynced: Instant? = null,
    val failure: SyncFailure? = null,
    val photosOffline: Boolean = false,
    val progress: SyncProgress? = null,
)

/** How many of the recipes a run loads are on the phone by now. */
data class SyncProgress(val done: Int, val total: Int)

/** What happens on the phone to what the server has too. What only the phone has always stays. */
enum class AfterDisconnect { KeepData, RemoveData }

/**
 * Keeps recipes, plan and lists the same on the phone and on a server, after every change and every few hours. A run that
 * is stopped loses nothing: the next one goes on.
 */
interface ServerSync {
    val status: Flow<SyncStatus>

    /** Finds the server at an address as the cook types it, such as "mealie.home" or "192.168.1.5:9000". */
    suspend fun find(address: String): FoundServer

    /**
     * What the phone has stays, and is joined with what the server has. The [secret] is the password of the [user], or
     * without a user a token the cook made in the server's settings.
     */
    suspend fun connect(server: FoundServer, user: String?, secret: String)

    suspend fun disconnect(data: AfterDisconnect)

    fun syncNow()

    fun stop()

    /** Loads all photos now, so that they show without a connection. Otherwise each is loaded when it is first shown. */
    suspend fun setPhotosOffline(offline: Boolean)
}
