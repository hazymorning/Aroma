package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.inTheClear
import app.aroma.data.sync.FoundServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

/**
 * The sign-in to Mealie. For a password Aroma gets a token of its own, which Mealie takes back when the phone disconnects,
 * or as soon as it can be reached again after that.
 */
class MealieConnection(private val store: SessionStore, userAgent: String, private val deviceName: String) {
    private val clients = MealieClientFactory(userAgent, ::credentials)

    private val current = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = current.asStateFlow()

    private val changes = Mutex()

    @Volatile
    private var cachedApi: Pair<String, MealieApi>? = null

    suspend fun restore() {
        current.value = store.load()
    }

    fun credentials(): Credentials? = current.value?.let { Credentials(baseUrl(it.serverUrl), it.token) }

    fun api(): MealieApi {
        val address = (current.value ?: throw AromaError.Unauthorized()).serverUrl
        cachedApi?.let { (known, api) -> if (known == address) return api }
        return clients.create(baseUrl(address)).also { cachedApi = address to it }
    }

    /** Finds the server someone means with [input]. If there is none, the error is that of the first address tried. */
    suspend fun probe(input: String): FoundServer {
        var firstError: AromaError? = null
        for (url in serverAddresses(input)) {
            try {
                return ask(url)
            } catch (error: Throwable) {
                val failure = error.toMealieError()
                if (failure is AromaError.UnsupportedVersion) throw failure
                firstError = firstError ?: failure
            }
        }
        throw firstError ?: AromaError.HostNotFound()
    }

    private suspend fun ask(url: HttpUrl): FoundServer {
        val answer = clients.create(url).about()
        if (answer.code() == NOT_FOUND) throw AromaError.NotMealie()
        val about = answer.read()
        if (about.version.isBlank()) throw AromaError.NotMealie()
        if (!MealieVersion.isSupported(about.version)) throw AromaError.UnsupportedVersion(about.version)
        // An http address may lead to https. The password only goes to the address that answered.
        val answeredAt = answer.raw().request.url
        val address = "$answeredAt".substringBefore("/$ABOUT")
        return FoundServer(address, about.version.removePrefix("v"), about.allowPasswordLogin, inTheClear(address))
    }

    /** Reads the user before it asks for a token, so that a sign-in that fails leaves no token behind in Mealie. */
    suspend fun signIn(server: FoundServer, username: String, password: String) {
        val api = clients.create(baseUrl(server.address))
        val sessionToken = signingIn(401, 400) { api.signIn(username.trim(), password).accessToken }
        val bearer = "Bearer $sessionToken"
        val user = mealieCall { api.currentUser(bearer) }
        // The session token ends after some days. It only has to do if Mealie gives no other.
        val token = mealieCall { unlessRefused { api.createApiToken(NameDto("Aroma ($deviceName)"), bearer) } }
        start(server, token?.token ?: sessionToken, token?.id, user)
    }

    /** With a token the user made. Mealie is never asked to take it back. */
    suspend fun signInWithToken(server: FoundServer, token: String) {
        val api = clients.create(baseUrl(server.address))
        val user = signingIn(401) { api.currentUser("Bearer ${token.trim()}") }
        start(server, token.trim(), null, user)
    }

    /** Takes over what changed in Mealie: the user's name, the version and whether it has an AI. */
    suspend fun refresh() {
        val api = api()
        val user = mealieCall { api.currentUser() }
        val version = mealieCall { api.about().read() }.version.removePrefix("v")
        val ai =
            if (MealieVersion.isAtLeast(version, AI_MAJOR, AI_MINOR)) {
                mealieCall { api.group() }.aiProviderSettings
            } else {
                null
            }
        changes.withLock {
            val session = current.value ?: return
            // A different account or group may have a completely different set of recipes.
            if (session.userId != user.id || (session.groupId != null && session.groupId != user.groupId)) {
                throw AromaError.Unauthorized()
            }
            val changed =
                session.copy(
                    groupId = user.groupId,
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

    /** Signs out at once. False if Mealie could not be asked yet to take the token back. */
    suspend fun end(): Boolean {
        changes.withLock {
            val session = current.value ?: return true
            store.clear(revoke = session.tokenId?.let { Revocation(session.serverUrl, it, session.token) })
            current.value = null
        }
        return revokeEndedTokens()
    }

    /** False as long as a server that has to take back a token is out of reach. */
    suspend fun revokeEndedTokens(): Boolean {
        var done = true
        for ((stored, revocation) in store.revocations()) {
            if (revoke(revocation)) store.revoked(stored) else done = false
        }
        return done
    }

    /** False if Mealie did not answer in time. Many servers can only be reached at home. */
    private suspend fun revoke(revocation: Revocation): Boolean =
        withTimeoutOrNull(RevokePatience) {
            try {
                clients.create(baseUrl(revocation.serverUrl)).deleteApiToken(revocation.tokenId, "Bearer ${revocation.token}")
                true
            } catch (_: IOException) {
                false
            } catch (error: HttpException) {
                // Mealie refuses a token that was already deleted there. An error of the server can come from a proxy before it.
                error.code() !in 500..599
            }
        } ?: false

    private suspend fun start(server: FoundServer, token: String, tokenId: Int?, user: UserDto) =
        changes.withLock {
            val session =
                Session(
                    serverUrl = server.address,
                    token = token,
                    tokenId = tokenId,
                    userId = user.id,
                    groupId = user.groupId,
                    username = user.username,
                    fullName = user.fullName.orEmpty(),
                    serverVersion = server.version,
                )
            store.save(session)
            current.value = session
        }

    private suspend fun <T> signingIn(vararg refusals: Int, block: suspend () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            throw if (error is HttpException && error.code() in refusals) AromaError.InvalidCredentials() else error.toMealieError()
        }

    private fun <T : Any> Response<T>.read(): T = body() ?: throw HttpException(this)

    companion object {
        fun baseUrl(address: String): HttpUrl = "$address/".toHttpUrl()

        private val RevokePatience = 5.seconds

        /** Since 3.23 Mealie can import with AI. */
        private const val AI_MAJOR = 3
        private const val AI_MINOR = 23
    }
}

object MealieVersion {
    /** Before 2.0 Mealie had no households, whose plans, lists and cookbooks Aroma syncs. */
    fun isSupported(version: String): Boolean = isAtLeast(version, 2, 0)

    /** A development build counts as newer than any version. */
    fun isAtLeast(version: String, major: Int, minor: Int): Boolean {
        val parts = version.removePrefix("v").split('.').map { it.toIntOrNull() }
        val versionMajor = parts.getOrNull(0) ?: return true
        val versionMinor = parts.getOrNull(1) ?: 0
        return versionMajor > major || (versionMajor == major && versionMinor >= minor)
    }
}
