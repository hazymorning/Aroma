package app.aroma.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.aroma.data.TolerantJson
import app.aroma.data.attempt
import kotlinx.coroutines.flow.first
import kotlinx.serialization.KSerializer

/** Something Aroma goes on with after it was closed. It lies beside the settings, and what cannot be read counts as nothing. */
class StoredValue<T : Any>(private val dataStore: DataStore<Preferences>, name: String, private val serializer: KSerializer<T>) {
    private val key = stringPreferencesKey(name)

    suspend fun read(): T? = attempt { dataStore.data.first()[key]?.let { TolerantJson.decodeFromString(serializer, it) } }.getOrNull()

    /** On a full phone it is not stored, which only matters once Aroma is closed. */
    suspend fun write(value: T?) {
        attempt {
            dataStore.edit { if (value != null) it[key] = TolerantJson.encodeToString(serializer, value) else it.remove(key) }
        }
    }
}
