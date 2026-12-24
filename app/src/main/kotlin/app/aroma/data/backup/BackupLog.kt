package app.aroma.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import app.aroma.data.attempt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/** The [last] backup made, by hand or automatically, and whether an automatic backup [failed] after it. */
data class BackupStatus(val last: Instant? = null, val failed: Boolean = false)

/** A backup counts even if it cannot be noted, as on a full phone. */
class BackupLog(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        val last = longPreferencesKey("backup_last")
        val failed = longPreferencesKey("backup_failed")
    }

    val status: Flow<BackupStatus> =
        dataStore.data.map { prefs ->
            val last = prefs[Keys.last]
            BackupStatus(
                last = last?.let(Instant::ofEpochMilli),
                // Older versions kept a failure after the backup that followed it, so only a later one counts.
                failed = prefs[Keys.failed]?.let { it > (last ?: 0L) } ?: false,
            )
        }

    suspend fun made(at: Long) =
        note {
            it[Keys.last] = at
            it.remove(Keys.failed)
        }

    suspend fun failed(at: Long) = note { it[Keys.failed] = at }

    suspend fun clearFailure() = note { it.remove(Keys.failed) }

    suspend fun forget() =
        note {
            it.remove(Keys.last)
            it.remove(Keys.failed)
        }

    private suspend fun note(change: (MutablePreferences) -> Unit) {
        attempt { dataStore.edit(change) }
    }
}
