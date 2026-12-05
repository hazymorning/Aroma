package app.aroma.data.reminder

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.aroma.core.model.Recipe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.days

/** An unrated recipe cooked in Aroma; name and photo are as they were at the time. */
@Serializable
data class CookedRecipe(
    val recipeId: String,
    val name: String,
    val photoId: String? = null,
    val cookedAt: Long,
)

/** Keeps only the last unrated cooked recipe for Home to ask about, as a nudge rather than a to-do list. */
class RatingReminder(private val dataStore: DataStore<Preferences>, private val now: () -> Long = System::currentTimeMillis) {
    private val key = stringPreferencesKey("rating_reminder")

    val pending: Flow<CookedRecipe?> =
        dataStore.data.map { prefs ->
            prefs[key]
                ?.let { runCatching { ReminderJson.decodeFromString(CookedRecipe.serializer(), it) }.getOrNull() }
                ?.takeIf { now() - it.cookedAt < KEEP.inWholeMilliseconds }
        }

    suspend fun cooked(recipe: Recipe) {
        val cooked = CookedRecipe(recipe.id, recipe.name, recipe.photo?.id, now())
        dataStore.edit { it[key] = ReminderJson.encodeToString(CookedRecipe.serializer(), cooked) }
    }

    /** With [recipeId], clears only that recipe's reminder, so rating one leaves another's alone. */
    suspend fun clear(recipeId: String? = null) {
        dataStore.edit { prefs ->
            val current = prefs[key]?.let { runCatching { ReminderJson.decodeFromString(CookedRecipe.serializer(), it) }.getOrNull() }
            if (recipeId == null || current == null || current.recipeId == recipeId) prefs.remove(key)
        }
    }

    private companion object {
        /** After a few days nobody remembers how it tasted. */
        val KEEP = 3.days

        /** A reminder an older version stored in another shape reads as none. */
        val ReminderJson = Json { ignoreUnknownKeys = true }
    }
}
