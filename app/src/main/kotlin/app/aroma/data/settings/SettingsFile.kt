package app.aroma.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import app.aroma.data.AromaError
import java.io.IOException

/** If the file is damaged, Aroma starts with its defaults instead of not at all. */
fun settingsFile(context: Context): DataStore<Preferences> =
    SettingsFile(
        PreferenceDataStoreFactory.create(corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }) {
            context.preferencesDataStoreFile("aroma")
        },
    )

/** The device is full when a setting cannot be saved, which is no lack of a connection. */
private class SettingsFile(private val file: DataStore<Preferences>) : DataStore<Preferences> by file {
    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
        try {
            file.updateData(transform)
        } catch (error: IOException) {
            throw AromaError.DeviceFull(error)
        }
}
