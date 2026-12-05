package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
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

/** A Mealie server found where the user pointed: its address as Aroma shows it, its version, and whether it takes passwords. */
data class ServerInfo(val url: String, val version: String, val allowPasswordLogin: Boolean)

/**
 * The connection to the user's Mealie: the server behind what they typed, signing in with a password
 * or with a token made in Mealie, and the [session], kept encrypted, until the connection ends. A
 * password is traded for a token of Aroma's own, named after the phone, which is revoked when the
 * connection ends; one Mealie cannot be asked about now is revoked at a later start. Nothing here
 * touches the phone's data.
 */
class MealieConnection(private val store: SessionStore, private val clients: MealieClientFactory, private val deviceName: String) {
    private val current = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = current.asStateFlow()

    // Signing in, reading the user again and ending never interleave, so nothing brings back a session that just ended.
    private val changes = Mutex()

    @Volatile
    private var cachedApi: Pair<String, MealieApi>? = null

    /** Reads the session kept from before, as at a start. */
    suspend fun restore() {
        current.value = store.load()
    }

    /** Server and token of the session, for the requests to that server alone. */
    fun credentials(): Credentials? = current.value?.let { Credentials(baseUrl(it.serverUrl), it.token) }

    /** The API of the server of the session; [AromaError.Unauthorized] where there is none. */
    fun api(): MealieApi {
        val session = current.value ?: throw AromaError.Unauthorized()
        cachedApi?.let { (url, api) -> if (url == session.serverUrl) return api }
        return clients.create(baseUrl(session.serverUrl)).also { cachedApi = session.serverUrl to it }
    }

    /**
     * Finds the Mealie server behind what the user typed. Without a scheme, https is tried first;
     * plain http only for hosts on a home network (see [ServerAddress]).
     */
    suspend fun probe(input: String): ServerInfo {
        val candidates = ServerAddress.candidates(input)
        if (candidates.isEmpty()) throw AromaError.HostNotFound()
        var firstError: AromaError? = null
        for (url in candidates) {
            try {
                val about = clients.create(url).about()
                if (about.version.isBlank()) throw AromaError.NotMealie()
                if (!MealieVersion.isSupported(about.version)) throw AromaError.UnsupportedVersion(about.version)
                return ServerInfo(ServerAddress.display(url), about.version.removePrefix("v"), about.allowPasswordLogin)
            } catch (error: Throwable) {
                val failure = error.toAromaError()
                if (failure is AromaError.UnsupportedVersion) throw failure
                firstError = firstError ?: if (failure is AromaError.NotFound) AromaError.NotMealie() else failure
            }
        }
        throw firstError ?: AromaError.HostNotFound()
    }

    /**
     * Signs in with username and password, then trades the short-lived session token for a long-lived
     * API token named after this phone. The user is read first: a token made for a sign-in that then
     * fails would stay valid with nobody holding it.
     */
    suspend fun signIn(server: ServerInfo, username: String, password: String): Session {
        val api = clients.create(baseUrl(server.url))
        val accessToken = signingIn(401, 400) { api.signIn(username.trim(), password).accessToken }
        val bearer = "Bearer $accessToken"
        val user = mealieCall { api.currentUser(bearer) }
        val apiToken =
            try {
                mealieCall { api.createApiToken(ApiTokenRequest("Aroma ($deviceName)"), bearer) }
            } catch (_: AromaError) {
                // Servers that refuse API tokens still take the session token until it runs out.
                null
            }
        return start(server, apiToken?.token ?: accessToken, apiToken?.id, user)
    }

    /** Signs in with a token the user made in Mealie, which stays theirs: ending the connection leaves it valid. */
    suspend fun signInWithToken(server: ServerInfo, token: String): Session {
        val api = clients.create(baseUrl(server.url))
        val user = signingIn(401) { api.currentUser("Bearer ${token.trim()}") }
        return start(server, token.trim(), null, user)
    }

    /**
     * Reads the signed-in user and the server again: a new name given in Mealie is the one the timeline
     * gets, and an update of Mealie, or an AI its admin set up since, is what Aroma goes by.
     */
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
                    email = user.email,
                    serverVersion = version.ifBlank { session.serverVersion },
                    ai = ai?.aiEnabled == true,
                    aiPhotos = ai?.aiEnabled == true && ai.imageProviderEnabled,
                )
            if (changed == session) return
            store.save(changed)
            current.value = changed
        }
    }

    /**
     * Ends the connection at once, so no request carries the token any more, and revokes the token
     * Aroma made. The token is kept, encrypted, until Mealie answers: when it is out of reach now, or
     * Android ends the app first, it is revoked at a later start.
     */
    suspend fun end() {
        changes.withLock {
            val session = current.value ?: return
            store.clear(revoke = session.tokenId?.let { Revocation(session.serverUrl, it, session.token) })
            cachedApi = null
            current.value = null
        }
        revokeEndedTokens()
    }

    /**
     * Revokes the tokens of ended connections, if Mealie answers within a few seconds. A token is
     * forgotten once Mealie took it back or refused to; one it could not be asked about is tried again later.
     */
    suspend fun revokeEndedTokens() {
        for (revocation in store.revocations()) {
            val api = clients.create(baseUrl(revocation.serverUrl))
            val answered =
                withTimeoutOrNull(REVOKE_PATIENCE) {
                    try {
                        api.deleteApiToken(revocation.tokenId, "Bearer ${revocation.token}")
                        true
                    } catch (_: IOException) {
                        // Out of reach: many servers answer only at home.
                        false
                    } catch (error: HttpException) {
                        // Mealie refuses a token revoked in its settings already; a 5xx may be a proxy in front of a Mealie that is down.
                        error.code() !in 500..599
                    }
                } ?: false
            if (answered) store.revoked(revocation)
        }
    }

    private suspend fun start(server: ServerInfo, token: String, tokenId: Int?, user: UserDto): Session =
        changes.withLock {
            val session =
                Session(
                    serverUrl = server.url,
                    token = token,
                    tokenId = tokenId,
                    userId = user.id,
                    username = user.username,
                    fullName = user.fullName.orEmpty(),
                    email = user.email,
                    groupSlug = user.groupSlug,
                    serverVersion = server.version,
                    allowPasswordLogin = server.allowPasswordLogin,
                )
            store.save(session)
            cachedApi = null
            current.value = session
            session
        }

    /** Runs [block], a sign-in: Mealie answering with one of the [refusals] means the credentials are wrong. */
    private suspend fun <T> signingIn(vararg refusals: Int, block: suspend () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            throw if (error is HttpException && error.code() in refusals) AromaError.InvalidCredentials() else error.toAromaError()
        }

    companion object {
        fun baseUrl(serverUrl: String): HttpUrl = "$serverUrl/".toHttpUrl()

        private val REVOKE_PATIENCE = 5.seconds

        /** Mealie 3.23 brought the import with the group's AI. */
        private const val AI_MAJOR = 3
        private const val AI_MINOR = 23
    }
}

object MealieVersion {
    /** Mealie 2.0 introduced households, which Aroma relies on. Development builds are accepted. */
    fun isSupported(version: String): Boolean {
        val major = version.removePrefix("v").substringBefore('.').toIntOrNull() ?: return true
        return major >= 2
    }

    /** Whether [version] is [major].[minor] or newer; development builds count as newest. */
    fun isAtLeast(version: String, major: Int, minor: Int): Boolean {
        val parts = version.removePrefix("v").split('.').map { it.toIntOrNull() }
        val versionMajor = parts.getOrNull(0) ?: return true
        val versionMinor = parts.getOrNull(1) ?: 0
        return versionMajor > major || (versionMajor == major && versionMinor >= minor)
    }
}
