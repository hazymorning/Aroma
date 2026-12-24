package app.aroma.data.reminder

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.aroma.data.TolerantJson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.days

/** Home asks about the last recipe cooked without a rating, never about several at once. */
class RatingReminder(private val dataStore: DataStore<Preferences>) {
    private val key = stringPreferencesKey("rating_reminder")

    /** The id of the recipe to ask about. After a few days nobody remembers how it tasted. */
    val pending: Flow<String?> =
        dataStore.data
            .map { prefs -> stored(prefs)?.takeIf { System.currentTimeMillis() - it.cookedAt < KEEP.inWholeMilliseconds }?.recipeId }
            .distinctUntilChanged()

    suspend fun cooked(recipeId: String) {
        val cooked = CookedRecipe(recipeId, System.currentTimeMillis())
        dataStore.edit { it[key] = TolerantJson.encodeToString(CookedRecipe.serializer(), cooked) }
    }

    /** Rating one recipe leaves the question about another alone. */
    suspend fun clear(recipeId: String) {
        dataStore.edit { prefs -> if (stored(prefs)?.recipeId == recipeId) prefs.remove(key) }
    }

    suspend fun forget() {
        dataStore.edit { it.remove(key) }
    }

    private fun stored(prefs: Preferences): CookedRecipe? =
        prefs[key]?.let { runCatching { TolerantJson.decodeFromString(CookedRecipe.serializer(), it) }.getOrNull() }

    @Serializable
    private data class CookedRecipe(val recipeId: String, val cookedAt: Long)

    private companion object {
        val KEEP = 3.days
    }
}
