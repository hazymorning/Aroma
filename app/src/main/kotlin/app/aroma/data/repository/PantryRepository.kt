package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.format.Pantry
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.TolerantJson
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.PantryNeedsEntity
import app.aroma.data.local.observe
import app.aroma.data.local.toIngredient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class PantryIndex(val recipes: List<PantryRecipe>, val read: Int, val total: Int) {
    val isComplete: Boolean get() = read >= total
}

class PantryRepository(private val database: AromaDatabase, private val recipes: RecipeRepository) {
    private val dao = database.recipes()
    private val filling = Mutex()
    private val decoded = ConcurrentHashMap<String, Pair<Long, List<PantryNeed>>>()

    val index: Flow<PantryIndex> = database.observe("recipe", "pantry_needs", "recipe_organizer", "organizer") { load() }

    private suspend fun load(): PantryIndex {
        val summaries = recipes.read(RecipeQuery())
        val read = dao.pantryNeeds(FORMAT).associateBy { it.recipeId }
        val known = summaries.mapNotNull { summary -> read[summary.id]?.let { PantryRecipe(summary, needsOf(it)) } }
        return PantryIndex(known, read = known.size, total = summaries.size)
    }

    suspend fun fill() =
        filling.withLock {
            dao.unreadForPantry(FORMAT).chunked(CHUNK).forEach { chunk ->
                val rows =
                    withContext(Dispatchers.Default) {
                        chunk.map { recipe ->
                            val needs = Pantry.needs(dao.ingredients(recipe.id).map { it.toIngredient() })
                            PantryNeedsEntity(recipe.id, FORMAT, recipe.updatedAt, TolerantJson.encodeToString(needs))
                        }
                    }
                database.withTransaction {
                    val there = dao.existing(chunk.map { it.id })
                    dao.upsertPantryNeeds(rows.filter { it.recipeId in there })
                }
            }
        }

    private fun needsOf(row: PantryNeedsEntity): List<PantryNeed> {
        decoded[row.recipeId]?.let { (version, needs) -> if (version == row.recipeVersion) return needs }
        val needs = runCatching { TolerantJson.decodeFromString<List<PantryNeed>>(row.needs) }.getOrDefault(emptyList())
        return needs.also { decoded[row.recipeId] = row.recipeVersion to it }
    }

    private companion object {
        const val FORMAT = 2
        const val CHUNK = 100
    }
}
