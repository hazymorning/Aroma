package app.aroma.data.sync

import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** A server found at the address the user typed, before they sign in to it. */
data class FoundServer(val address: String, val version: String, val passwordSignIn: Boolean)

/** The account the phone's data is kept in step with: where, as whom, and the server's version. */
data class SyncAccount(val address: String, val user: String, val version: String)

/** Why keeping in step failed the last time. */
enum class SyncFailure {
    /** The server did not answer, or not as a server does. */
    Unreachable,

    /** The server no longer takes the sign-in: the token was revoked, or the user was removed. */
    SignedOut,

    /** The server answered with an error of its own. */
    ServerError,
}

/**
 * How keeping in step goes, as the settings show it: with which account, whether it runs right now,
 * when it last went through, and what went wrong since; and whether every photo is kept on the phone.
 */
data class SyncStatus(
    val account: SyncAccount? = null,
    val running: Boolean = false,
    val lastSynced: Instant? = null,
    val failure: SyncFailure? = null,
    val photosOffline: Boolean = false,
)

/** What becomes of the phone's data that is the server's too, when the server is disconnected. */
enum class AfterDisconnect { KeepData, RemoveData }

/**
 * The server the phone keeps its recipes, plan and lists in step with, as far as the screens see it.
 * Keeping in step runs in the background, by itself, after changes and now and then; [syncNow] asks
 * for it at once, and [stop] ends a run, which loses nothing: the next one goes on from there.
 */
interface ServerSync {
    val status: Flow<SyncStatus>

    /** Finds the server behind what the user typed, such as "mealie.home" or "192.168.1.5:9000". */
    suspend fun find(address: String): FoundServer

    /** Signs in with a password and keeps in step from now on; the phone's data stays and is joined with the server's. */
    suspend fun connect(server: FoundServer, username: String, password: String)

    /** Signs in with a token made in the server's own settings. */
    suspend fun connectWithToken(server: FoundServer, token: String)

    /** Stops keeping in step and signs out; the data the server has too stays on the phone or goes, as [data] says. */
    suspend fun disconnect(data: AfterDisconnect)

    fun syncNow()

    fun stop()

    /** Keeps every photo on the phone, loading those it has not, or loads each only when it is first shown. */
    suspend fun setPhotosOffline(offline: Boolean)
}
