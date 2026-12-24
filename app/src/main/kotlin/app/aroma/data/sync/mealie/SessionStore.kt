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

/** The signed-in Mealie session; [ai] and [aiPhotos] are as of the last refresh. */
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
    val connectionId: String? = null,
    val groupId: String? = null,
)

/** A token Aroma created for an ended session, still to be revoked. */
@Serializable
data class Revocation(val serverUrl: String, val tokenId: Int, val token: String)

/** Stores the session and tokens still to revoke, always encrypted. */
class SessionStore(private val dataStore: DataStore<Preferences>, private val cipher: SecretCipher) {
    private val key = stringPreferencesKey("session")

    // Encrypted one by one, so a token can be added or removed without decrypting the others.
    private val revocationsKey = stringSetPreferencesKey("revocations")

    suspend fun load(): Session? {
        val stored = dataStore.data.first()[key] ?: return null
        return cipher.open(stored, Session.serializer())
    }

    suspend fun save(session: Session) {
        val sealed = cipher.seal(session, Session.serializer())
        dataStore.edit { it[key] = sealed }
    }

    /** Removes the session and queues [revoke] in one write, so the token survives process death. */
    suspend fun clear(revoke: Revocation? = null) {
        val kept = revoke?.let { cipher.seal(it, Revocation.serializer()) }
        dataStore.edit {
            it.remove(key)
            if (kept != null) it[revocationsKey] = it[revocationsKey].orEmpty() + kept
        }
    }

    /** Tokens queued by [clear] and not yet [revoked]. */
    suspend fun revocations(): List<Revocation> =
        dataStore.data
            .first()[revocationsKey]
            .orEmpty()
            .mapNotNull { cipher.open(it, Revocation.serializer()) }

    /** Drops [revocation] once Mealie revoked the token or never will. */
    suspend fun revoked(revocation: Revocation) {
        val stored =
            dataStore.data
                .first()[revocationsKey]
                .orEmpty()
                .filter { cipher.open(it, Revocation.serializer()) == revocation }
        dataStore.edit { it[revocationsKey] = it[revocationsKey].orEmpty() - stored }
    }
}
