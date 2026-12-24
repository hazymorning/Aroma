package app.aroma.data.ai

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.aroma.core.model.enumOrNull
import app.aroma.data.secret.SecretCipher
import app.aroma.data.secret.open
import app.aroma.data.secret.seal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

/** What the server at [address] reads for an import: with [links] pages the phone finds no recipe in, with [ai] texts. */
data class ServerReading(
    val address: String? = null,
    val links: Boolean = false,
    val ai: Boolean = false,
    val aiPhotos: Boolean = false,
)

/** [disclosed] once the user has read what goes to this AI, [configured] once they have chosen one. */
data class AiSettingsState(
    val setup: AiSetup = AiSetup(),
    val on: Boolean = false,
    val hasKey: Boolean = false,
    val disclosed: Boolean = false,
    val configured: Boolean = false,
    val server: ServerReading = ServerReading(),
) {
    /** Claude always needs a key, a server at home may not, and for Mealie it depends on what its admin set up. */
    val ready: Boolean
        get() =
            on &&
                when (setup.provider) {
                    AiProvider.Anthropic -> setup.model.isNotBlank() && hasKey
                    AiProvider.OpenAiCompatible -> setup.model.isNotBlank()
                    AiProvider.Mealie -> server.ai
                }

    /** Mealie reads photos only if its admin allows it. */
    val readsPhotos: Boolean get() = ready && (setup.provider != AiProvider.Mealie || server.aiPhotos)
}

/**
 * The key is stored encrypted, never shown again and in no backup. It belongs to the server it was entered for
 * and is deleted when the address leads to another.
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

    /** Mealie's own AI saves what it imports in Mealie. */
    suspend fun atServer(): Boolean = state.first().let { it.ready && it.setup.provider == AiProvider.Mealie }

    suspend fun keyFor(address: String): String? {
        val sealed = dataStore.data.first()[Keys.key] ?: return null
        val server = AiSetup.serverOf(address) ?: return null
        return cipher.open(sealed, StoredKey.serializer())?.takeIf { AiSetup.serverOf(it.address) == server }?.value
    }

    /** Without a new [key] the one there stays, as long as the server is the same. A blank key deletes it. */
    suspend fun save(setup: AiSetup, key: String? = null) {
        val sealed = key?.trim()?.takeIf { it.isNotEmpty() }?.let { cipher.seal(StoredKey(setup.address, it), StoredKey.serializer()) }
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

    /** The user has read what goes to this server. Another one asks again. */
    suspend fun disclose(setup: AiSetup) = dataStore.edit { prefs -> setup.server?.let { prefs[Keys.disclosed] = it } }

    suspend fun forget() =
        dataStore.edit { prefs ->
            listOf(Keys.on, Keys.provider, Keys.address, Keys.model, Keys.key, Keys.disclosed).forEach { prefs.remove(it) }
        }

    /** Claude is asked at Anthropic only, even if a restored backup names another address. */
    private fun setupOf(prefs: Preferences, server: ServerReading): AiSetup =
        when (val provider = enumOrNull<AiProvider>(prefs[Keys.provider])) {
            AiProvider.OpenAiCompatible -> AiSetup(provider, prefs[Keys.address].orEmpty(), prefs[Keys.model].orEmpty())
            AiProvider.Mealie -> AiSetup(provider, server.address.orEmpty(), model = "")
            else -> AiSetup(model = prefs[Keys.model] ?: AiSetup.CLAUDE)
        }

    @Serializable
    private class StoredKey(val address: String, val value: String)
}
