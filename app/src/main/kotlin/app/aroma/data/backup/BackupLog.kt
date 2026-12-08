package app.aroma.data.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.Instant

/** The [last] backup made, by hand or automatically, and whether an automatic backup [failed] after it. */
data class BackupStatus(val last: Instant? = null, val failed: Boolean = false)

/**
 * The one record of the backups made, which every screen shows: [Backups] notes each backup it writes in full, and
 * [AutoBackups] each automatic one that fails. A note that cannot be written, as on a full disk, never fails the
 * backup it is about.
 */
class BackupLog(private val dataStore: DataStore<Preferences>) {
    private object Keys {
        // Named from the time only automatic backups were noted, so their dates carry over.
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

    /** A backup begun at [at] was written in full, which ends a failure before it. */
    suspend fun made(at: Long) =
        note {
            it[Keys.last] = at
            it.remove(Keys.failed)
        }

    /** An automatic backup begun at [at] could not be written. */
    suspend fun failed(at: Long) = note { it[Keys.failed] = at }

    /** A newly chosen folder starts without the failure of the one before. */
    suspend fun clearFailure() = note { it.remove(Keys.failed) }

    suspend fun forget() =
        note {
            it.remove(Keys.last)
            it.remove(Keys.failed)
        }

    private suspend fun note(change: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit(change)
        } catch (_: IOException) {
            // The backup itself is complete or reported where it ran; only its note is missing.
        }
    }
}
