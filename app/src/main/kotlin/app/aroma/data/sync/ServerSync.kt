package app.aroma.data.sync

import kotlinx.coroutines.flow.Flow
import java.time.Instant

/** A server found at the typed address, before sign-in; [inTheClear] when it takes plain http outside the home network. */
data class FoundServer(
    val address: String,
    val version: String,
    val passwordSignIn: Boolean,
    val inTheClear: Boolean = false,
    /** Explicit address change from a connected account. Ordinary sign-in cannot switch servers. */
    val movingFrom: String? = null,
)

data class SyncAccount(val address: String, val user: String, val version: String)

enum class SyncFailure {
    /** No answer, or not from a Mealie server. */
    Unreachable,

    /** Token revoked or user removed. */
    SignedOut,

    ServerError,
}

enum class SyncPhase { Organizers, Catalog, Incoming, Missing, Outgoing, Ratings, History, Cookbooks, Plan, Shopping, Photos }

enum class SyncPause {
    Manual, WaitingForNetwork, Network, Android, Retry, Authentication, ScopeChanged, Forbidden, InvalidResponse, Storage, AmbiguousCreate,
}

class SyncScopeChanged : IllegalStateException("Disconnect before changing the server, user or group.")

enum class SyncStopReason {
    Unknown, AppCancelled, Preempted, TimeLimit, DeviceState, LowBattery, NeedsCharging, LostNetwork, NeedsIdle,
    LowStorage, Quota, BackgroundRestricted, AppStandby, UserStopped, SystemProcessing, LaunchTimeChanged, ForegroundServiceTimeout,
}

data class SyncProgress(
    val phase: SyncPhase,
    val listed: Int,
    val processed: Int,
    val saved: Int,
    val estimated: Int? = null,
    val pause: SyncPause? = null,
    val stopReason: SyncStopReason? = null,
    val deferred: Int = 0,
    val added: Int = 0,
    val updated: Int = 0,
    val unchanged: Int = 0,
)

/** Sync state as the settings show it. */
data class SyncStatus(
    val account: SyncAccount? = null,
    val running: Boolean = false,
    val lastSynced: Instant? = null,
    val failure: SyncFailure? = null,
    val photosOffline: Boolean = false,
    val progress: SyncProgress? = null,
)

/** Whether synced data stays on the phone after disconnecting. */
enum class AfterDisconnect { KeepData, RemoveData }

/**
 * Sync of recipes, plan and lists with a server, as the UI sees it. Runs in the background after changes and
 * periodically; [stop] pauses the current sync until [syncNow] resumes it.
 */
interface ServerSync {
    val status: Flow<SyncStatus>

    /** Finds the server behind input such as "mealie.home" or "192.168.1.5:9000". */
    suspend fun find(address: String): FoundServer

    /** Signs in and starts syncing; local data is kept and merged with the server's. */
    suspend fun connect(server: FoundServer, username: String, password: String)

    /** Signs in with an API token created in the server's settings. */
    suspend fun connectWithToken(server: FoundServer, token: String)

    /** Stops syncing and signs out; [data] decides whether synced data stays on the phone. */
    suspend fun disconnect(data: AfterDisconnect)

    fun syncNow()

    fun stop()

    /** Downloads all photos now, or loads each one when first shown. */
    suspend fun setPhotosOffline(offline: Boolean)
}
