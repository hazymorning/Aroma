package app.aroma.data.ai

import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.aroma.data.secret.SecretCipher
import app.aroma.data.sync.ServerReading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * [disclosed] means the user saw what goes to this server; [configured] is false for the built-in default.
 * [server] holds the sync server's capabilities, which Mealie's AI depends on.
 */
data class AiSettingsState(
    val setup: AiSetup,
    val on: Boolean,
    val hasKey: Boolean,
    val disclosed: Boolean,
    val configured: Boolean = false,
    val server: ServerReading = ServerReading(),
) {
    /** On, with a model and a key where needed; for Mealie, when the server has an AI set up. */
    val ready: Boolean
        get() =
            on &&
                when (setup.provider) {
                    AiProvider.Anthropic -> setup.model.isNotBlank() && hasKey
                    AiProvider.OpenAiCompatible -> setup.model.isNotBlank()
                    AiProvider.Mealie -> server.ai
                }

    /** Mealie's AI reads photos only if its admin enabled image support. */
    val readsPhotos: Boolean get() = ready && (setup.provider != AiProvider.Mealie || server.aiPhotos)
}

/**
 * The key is encrypted with a Keystore key, never shown again and excluded from backups. It is bound to
 * the server it was entered for and dropped when the address points elsewhere.
 */
class AiSettings(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
    private val server: Flow<ServerReading>,
) {
    private object Keys {
        val on = booleanPreferencesKey("ai_on")
        val provider = stringPreferencesKey("ai_provider")
        val address = stringPreferencesKey("ai_address")
        val model = stringPreferencesKey("ai_model")
        val key = stringPreferencesKey("ai_key")

        /** Server whose data disclosure the user has seen. */
        val disclosed = stringPreferencesKey("ai_disclosed")
    }

    val state: Flow<AiSettingsState> =
        combine(dataStore.data, server) { prefs, reading ->
            val setup = setupOf(prefs, reading)
            AiSettingsState(
                setup = setup,
                on = prefs[Keys.on] ?: false,
                hasKey = prefs[Keys.key] != null,
                disclosed = setup.server != null && prefs[Keys.disclosed] == setup.server,
                configured = prefs[Keys.provider] != null,
                server = reading,
            )
        }

    /** Null if off or incomplete; Mealie needs neither model nor key. */
    suspend fun current(): Pair<AiSetup, String?>? {
        val prefs = dataStore.data.first()
        val setup = setupOf(prefs, server.first())
        if (prefs[Keys.on] != true) return null
        if (setup.provider == AiProvider.Mealie) return setup to null
        if (setup.model.isBlank()) return null
        val key = keyFor(setup.address)
        if (key == null && setup.provider == AiProvider.Anthropic) return null
        return setup to key
    }

    /** True when Mealie's AI is ready; it creates imported recipes in Mealie itself. */
    suspend fun atServer(): Boolean = state.first().let { it.ready && it.setup.provider == AiProvider.Mealie }

    /** Null unless the stored key was entered for the same server, so a key never goes elsewhere. */
    suspend fun keyFor(address: String): String? {
        val sealed = dataStore.data.first()[Keys.key] ?: return null
        val server = AiSetup.serverOf(address) ?: return null
        return decrypt(sealed)?.takeIf { AiSetup.serverOf(it.address) == server }?.value
    }

    /** A null [key] keeps the stored key while the server stays the same; a blank key removes it. */
    suspend fun save(setup: AiSetup, key: String? = null) {
        val sealed = key?.trim()?.takeIf { it.isNotEmpty() }?.let { encrypt(StoredKey(setup.address, it)) }
        dataStore.edit { prefs ->
            val moved = prefs[Keys.address]?.let(AiSetup::serverOf) != setup.server
            prefs[Keys.provider] = setup.provider.name
            prefs[Keys.address] = setup.address
            prefs[Keys.model] = setup.model
            when {
                sealed != null -> prefs[Keys.key] = sealed
                key != null || moved -> prefs.remove(Keys.key)
            }
        }
    }

    suspend fun setOn(on: Boolean) = dataStore.edit { it[Keys.on] = on }

    /** Records the disclosure for this server only; a different server asks again. */
    suspend fun disclose(setup: AiSetup) = dataStore.edit { prefs -> setup.server?.let { prefs[Keys.disclosed] = it } }

    /** Clears the settings and key, e.g. when all data is deleted. */
    suspend fun forget() =
        dataStore.edit { prefs ->
            listOf(Keys.on, Keys.provider, Keys.address, Keys.model, Keys.key, Keys.disclosed).forEach { prefs.remove(it) }
        }

    private fun setupOf(prefs: Preferences, server: ServerReading): AiSetup {
        val provider = AiProvider.entries.firstOrNull { it.name == prefs[Keys.provider] } ?: AiProvider.Anthropic
        if (provider == AiProvider.Mealie) return AiSetup(provider, server.address.orEmpty(), model = "")
        val fallback = AiSetup()
        return AiSetup(provider, prefs[Keys.address] ?: fallback.address, prefs[Keys.model] ?: fallback.model)
    }

    private suspend fun encrypt(key: StoredKey): String =
        withContext(Dispatchers.IO) {
            Base64.encodeToString(cipher.encrypt(Stored.encodeToString(StoredKey.serializer(), key).encodeToByteArray()), Base64.NO_WRAP)
        }

    private suspend fun decrypt(sealed: String): StoredKey? =
        withContext(Dispatchers.IO) {
            runCatching {
                Stored.decodeFromString(
                    StoredKey.serializer(),
                    cipher.decrypt(Base64.decode(sealed, Base64.NO_WRAP)).decodeToString(),
                )
            }.getOrNull()
        }

    /** The address binds the key to the server it was entered for. */
    @Serializable
    private data class StoredKey(val address: String, val value: String)

    private companion object {
        val Stored = Json { ignoreUnknownKeys = true }
    }
}
