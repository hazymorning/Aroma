package app.aroma.data.sync.mealie

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aroma.data.secret.SecretCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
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
    val email: String = "",
    val groupSlug: String? = null,
    val serverVersion: String = "",
    val allowPasswordLogin: Boolean = true,
    val ai: Boolean = false,
    val aiPhotos: Boolean = false,
)

/** A token Aroma created for an ended session, still to be revoked. */
@Serializable
data class Revocation(val serverUrl: String, val tokenId: Int, val token: String)

/**
 * Stores the session and tokens still to revoke, always encrypted. Keystore calls go through another process
 * and can be slow, so the cipher runs off the main thread.
 */
class SessionStore(private val dataStore: DataStore<Preferences>, private val cipher: SecretCipher) {
    private val key = stringPreferencesKey("session")

    // Encrypted one by one, so a token can be added or removed without decrypting the others.
    private val revocationsKey = stringSetPreferencesKey("revocations")

    suspend fun load(): Session? {
        val stored = dataStore.data.first()[key] ?: return null
        return decrypt(stored, Session.serializer())
    }

    suspend fun save(session: Session) {
        val encrypted = encrypt(session, Session.serializer())
        dataStore.edit { it[key] = encrypted }
    }

    /** Removes the session and queues [revoke] in one write, so the token survives process death. */
    suspend fun clear(revoke: Revocation? = null) {
        val kept = revoke?.let { encrypt(it, Revocation.serializer()) }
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
            .mapNotNull { decrypt(it, Revocation.serializer()) }

    /** Drops [revocation] once Mealie revoked the token or never will. */
    suspend fun revoked(revocation: Revocation) {
        val stored =
            dataStore.data
                .first()[revocationsKey]
                .orEmpty()
                .filter { decrypt(it, Revocation.serializer()) == revocation }
        dataStore.edit { it[revocationsKey] = it[revocationsKey].orEmpty() - stored }
    }

    private suspend fun <T> encrypt(value: T, serializer: KSerializer<T>): String {
        val plain = MealieJson.encodeToString(serializer, value).encodeToByteArray()
        val encrypted = withContext(Dispatchers.IO) { cipher.encrypt(plain) }
        return Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private suspend fun <T> decrypt(stored: String, serializer: KSerializer<T>): T? =
        withContext(Dispatchers.IO) {
            runCatching {
                val plain = cipher.decrypt(Base64.decode(stored, Base64.NO_WRAP))
                MealieJson.decodeFromString(serializer, plain.decodeToString())
            }.getOrNull()
        }
}
