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
 * The AI as the user set it up: who answers, at which address, with which model, whether it is in
 * use, whether a key is kept for it, and whether the user was told what goes to its server.
 * [configured] is false while the setup is the one the app comes with. [server] is what the server
 * the phone keeps in step with reads, which Mealie's AI depends on; its address is the setup's then.
 */
data class AiSettingsState(
    val setup: AiSetup,
    val on: Boolean,
    val hasKey: Boolean,
    val disclosed: Boolean,
    val configured: Boolean = false,
    val server: ServerReading = ServerReading(),
) {
    /**
     * Whether the AI can be asked: switched on, with a model, and with a key where its service needs
     * one; Mealie's, where Mealie is connected and has an AI set up.
     */
    val ready: Boolean
        get() =
            on &&
                when (setup.provider) {
                    AiProvider.Anthropic -> setup.model.isNotBlank() && hasKey
                    AiProvider.OpenAiCompatible -> setup.model.isNotBlank()
                    AiProvider.Mealie -> server.ai
                }

    /** Whether the AI reads photos: any that can be asked, Mealie's where its admin set one up for images too. */
    val readsPhotos: Boolean get() = ready && (setup.provider != AiProvider.Mealie || server.aiPhotos)
}

/**
 * The AI the user set up, and the key that goes with it. The key is kept encrypted with a key of the
 * phone's Keystore and is never shown again; it belongs to the server it was entered for, goes there
 * only, and is dropped when the address leads to another server. Nothing of it is in a backup or export.
 * Mealie's AI is at the address of the Mealie connected, as [server] tells it.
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

        /** The server the user was told what goes to, before the first import with AI. */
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

    /**
     * The AI to read with and its key, where it is switched on: with a model and a key that belongs to
     * its server, or none where it needs none; Mealie's needs neither.
     */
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

    /** Whether the AI to read with is Mealie's, ready to be asked: it makes the recipes it reads in Mealie. */
    suspend fun atServer(): Boolean = state.first().let { it.ready && it.setup.provider == AiProvider.Mealie }

    /** The key kept for the server [address] leads to; null where there is none, or it belongs to another. */
    suspend fun keyFor(address: String): String? {
        val sealed = dataStore.data.first()[Keys.key] ?: return null
        val server = AiSetup.serverOf(address) ?: return null
        return decrypt(sealed)?.takeIf { AiSetup.serverOf(it.address) == server }?.value
    }

    /**
     * Keeps [setup], with [key] where one was entered; without one, the key there is stays as long as
     * the address leads to the same server. A blank key takes it away.
     */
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

    /** The user was told what goes to the AI at [setup]'s server; another server asks again. */
    suspend fun disclose(setup: AiSetup) = dataStore.edit { prefs -> setup.server?.let { prefs[Keys.disclosed] = it } }

    /** Forgets the AI and its key, as when all data is deleted. */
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

    /** A key with the address it was entered for. */
    @Serializable
    private data class StoredKey(val address: String, val value: String)

    private companion object {
        val Stored = Json { ignoreUnknownKeys = true }
    }
}
