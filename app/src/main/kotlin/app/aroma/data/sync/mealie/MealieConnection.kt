package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.inTheClear
import app.aroma.data.sync.FoundServer
import app.aroma.data.toAromaError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import retrofit2.HttpException
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * Sign-in and session for Mealie; never touches local data. A password sign-in creates an API token that is revoked
 * on disconnect, or later if Mealie is unreachable then.
 */
class MealieConnection(private val store: SessionStore, private val clients: MealieClientFactory, private val deviceName: String) {
    private val current = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = current.asStateFlow()

    // Serializes sign-in, refresh and end, so a refresh can't restore a session that just ended.
    private val changes = Mutex()

    @Volatile
    private var cachedApi: Pair<String, MealieApi>? = null

    /** Loads the stored session at startup. */
    suspend fun restore() {
        current.value = store.load()
    }

    /** For requests to the session's server only. */
    fun credentials(): Credentials? = current.value?.let { Credentials(baseUrl(it.serverUrl), it.token) }

    /** Throws [AromaError.Unauthorized] when signed out. */
    fun api(): MealieApi {
        val session = current.value ?: throw AromaError.Unauthorized()
        cachedApi?.let { (address, api) -> if (address == session.serverUrl) return api }
        return clients.create(baseUrl(session.serverUrl)).also { cachedApi = session.serverUrl to it }
    }

    /** Finds the server behind user input: https first, plain http only for private hosts (see [ServerAddress]). */
    suspend fun probe(input: String): FoundServer {
        val candidates = ServerAddress.candidates(input)
        if (candidates.isEmpty()) throw AromaError.HostNotFound()
        var firstError: AromaError? = null
        for (url in candidates) {
            try {
                val about = clients.create(url).about()
                if (about.version.isBlank()) throw AromaError.NotMealie()
                if (!MealieVersion.isSupported(about.version)) throw AromaError.UnsupportedVersion(about.version)
                val address = ServerAddress.display(url)
                return FoundServer(address, about.version.removePrefix("v"), about.allowPasswordLogin, inTheClear(address))
            } catch (error: Throwable) {
                val failure = error.toAromaError()
                if (failure is AromaError.UnsupportedVersion) throw failure
                firstError = firstError ?: if (failure is AromaError.NotFound) AromaError.NotMealie() else failure
            }
        }
        throw firstError ?: AromaError.HostNotFound()
    }

    /**
     * Trades a password sign-in for a long-lived API token named after the device. The user is read first,
     * so a failed sign-in leaves no orphaned token.
     */
    suspend fun signIn(server: FoundServer, username: String, password: String): Session {
        val api = clients.create(baseUrl(server.address))
        val accessToken = signingIn(401, 400) { api.signIn(username.trim(), password).accessToken }
        val bearer = "Bearer $accessToken"
        val user = mealieCall { api.currentUser(bearer) }
        val apiToken =
            try {
                mealieCall { api.createApiToken(ApiTokenRequest("Aroma ($deviceName)"), bearer) }
            } catch (_: AromaError) {
                // Servers that refuse API tokens still accept the session token until it expires.
                null
            }
        return start(server, apiToken?.token ?: accessToken, apiToken?.id, user)
    }

    /** The user's own token is never revoked on disconnect. */
    suspend fun signInWithToken(server: FoundServer, token: String): Session {
        val api = clients.create(baseUrl(server.address))
        val user = signingIn(401) { api.currentUser("Bearer ${token.trim()}") }
        return start(server, token.trim(), null, user)
    }

    /** Re-reads user and server, picking up renames, upgrades and a newly set up AI. */
    suspend fun refresh() {
        val api = api()
        val user = mealieCall { api.currentUser() }
        val version = mealieCall { api.about() }.version.removePrefix("v")
        val ai =
            if (MealieVersion.isAtLeast(version, AI_MAJOR, AI_MINOR)) {
                mealieCall { api.group() }.aiProviderSettings
            } else {
                null
            }
        changes.withLock {
            val session = current.value?.takeIf { it.userId == user.id } ?: return
            val changed =
                session.copy(
                    username = user.username,
                    fullName = user.fullName.orEmpty(),
                    serverVersion = version.ifBlank { session.serverVersion },
                    ai = ai?.aiEnabled == true,
                    aiPhotos = ai?.aiEnabled == true && ai.imageProviderEnabled,
                )
            if (changed == session) return
            store.save(changed)
            current.value = changed
        }
    }

    /** Drops the session at once so no request carries the token, then revokes it; false if that has to wait. */
    suspend fun end(): Boolean {
        changes.withLock {
            val session = current.value ?: return true
            store.clear(revoke = session.tokenId?.let { Revocation(session.serverUrl, it, session.token) })
            cachedApi = null
            current.value = null
        }
        return revokeEndedTokens()
    }

    /** Revokes tokens of ended sessions; false while a token whose server didn't answer in time waits for a later try. */
    suspend fun revokeEndedTokens(): Boolean {
        var done = true
        for (revocation in store.revocations()) {
            val api = clients.create(baseUrl(revocation.serverUrl))
            val answered =
                withTimeoutOrNull(RevokePatience) {
                    try {
                        api.deleteApiToken(revocation.tokenId, "Bearer ${revocation.token}")
                        true
                    } catch (_: IOException) {
                        // Unreachable; many servers are only reachable at home.
                        false
                    } catch (error: HttpException) {
                        // 4xx: already revoked in Mealie's settings. 5xx may be a proxy in front of a Mealie that is down.
                        error.code() !in 500..599
                    }
                } ?: false
            if (answered) store.revoked(revocation) else done = false
        }
        return done
    }

    private suspend fun start(server: FoundServer, token: String, tokenId: Int?, user: UserDto): Session =
        changes.withLock {
            val session =
                Session(
                    serverUrl = server.address,
                    token = token,
                    tokenId = tokenId,
                    userId = user.id,
                    username = user.username,
                    fullName = user.fullName.orEmpty(),
                    serverVersion = server.version,
                )
            store.save(session)
            cachedApi = null
            current.value = session
            session
        }

    /** Maps the HTTP codes in [refusals] to [AromaError.InvalidCredentials]. */
    private suspend fun <T> signingIn(vararg refusals: Int, block: suspend () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            throw if (error is HttpException && error.code() in refusals) AromaError.InvalidCredentials() else error.toAromaError()
        }

    companion object {
        fun baseUrl(address: String): HttpUrl = "$address/".toHttpUrl()

        private val RevokePatience = 5.seconds

        /** Mealie 3.23 added AI import. */
        private const val AI_MAJOR = 3
        private const val AI_MINOR = 23
    }
}

object MealieVersion {
    /** Mealie 2.0 introduced households, which Aroma relies on. Development builds are accepted. */
    fun isSupported(version: String): Boolean = isAtLeast(version, 2, 0)

    /** Whether [version] is [major].[minor] or newer; development builds count as newest. */
    fun isAtLeast(version: String, major: Int, minor: Int): Boolean {
        val parts = version.removePrefix("v").split('.').map { it.toIntOrNull() }
        val versionMajor = parts.getOrNull(0) ?: return true
        val versionMinor = parts.getOrNull(1) ?: 0
        return versionMajor > major || (versionMajor == major && versionMinor >= minor)
    }
}
