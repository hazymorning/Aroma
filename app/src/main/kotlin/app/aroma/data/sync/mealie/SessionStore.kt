package app.aroma.data.sync.mealie

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aroma.data.secret.SecretCipher
import app.aroma.data.secret.open
import app.aroma.data.secret.seal
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable
internal data class FirstDownload(
    val server: String,
    val user: String,
    val started: Long,
    val ids: List<String>,
)

@Serializable
data class Session(
    val serverUrl: String,
    val token: String,
    val tokenId: Int? = null,
    val userId: String,
    val username: String,
    val fullName: String = "",
    val serverVersion: String = "",
    val ai: Boolean = false,
    val aiPhotos: Boolean = false,
)

/** A token Aroma made for a session that ended. Mealie still has to take it back. */
@Serializable
data class Revocation(val serverUrl: String, val tokenId: Int, val token: String)

/** Every token is stored encrypted. */
class SessionStore(private val dataStore: DataStore<Preferences>, private val cipher: SecretCipher) {
    private val firstDownload = stringPreferencesKey("mealie_first_download")
    private val key = stringPreferencesKey("session")
    private val revocationsKey = stringSetPreferencesKey("revocations")

    internal suspend fun download(): FirstDownload? =
        dataStore.data.first()[firstDownload]?.let { cipher.open(it, FirstDownload.serializer()) }

    internal suspend fun remember(download: FirstDownload?) {
        val saved = download?.let { cipher.seal(it, FirstDownload.serializer()) }
        dataStore.edit {
            if (saved == null) it.remove(firstDownload) else it[firstDownload] = saved
        }
    }

    suspend fun load(): Session? {
        val stored = dataStore.data.first()[key] ?: return null
        return cipher.open(stored, Session.serializer())
    }

    suspend fun save(session: Session) {
        val sealed = cipher.seal(session, Session.serializer())
        dataStore.edit { it[key] = sealed }
    }

    /** Forgets the session and notes its token in one step, so that the token is taken back even if Android ends the app now. */
    suspend fun clear(revoke: Revocation?) {
        val kept = revoke?.let { cipher.seal(it, Revocation.serializer()) }
        dataStore.edit {
            it.remove(firstDownload)
            it.remove(key)
            if (kept != null) it[revocationsKey] = it[revocationsKey].orEmpty() + kept
        }
    }

    suspend fun revocations(): Map<String, Revocation> =
        buildMap {
            for (stored in dataStore.data.first()[revocationsKey].orEmpty()) {
                cipher.open(stored, Revocation.serializer())?.let { put(stored, it) }
            }
        }

    suspend fun revoked(stored: String) {
        dataStore.edit { it[revocationsKey] = it[revocationsKey].orEmpty() - stored }
    }
}
