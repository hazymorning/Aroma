package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.FoundLine
import app.aroma.core.model.Organizers
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookedEntity
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.RecipeEntity
import app.aroma.data.local.RecipeQueries
import app.aroma.data.local.lineWith
import app.aroma.data.local.observe
import app.aroma.data.local.rowsOf
import app.aroma.data.local.toRecipe
import app.aroma.data.local.toSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.Clock
import java.util.UUID
import kotlin.random.Random

/**
 * The content and the user's own marks (rating, favorite, cooking) have a time of change each, so the sync never takes
 * one for the other.
 */
class RecipeRepository(private val database: AromaDatabase, private val clock: Clock) {
    private val dao = database.recipes()
    private val organizers = database.organizers()
    private val cookbooks = database.cookbooks()

    fun recipes(query: RecipeQuery, limit: Int? = null): Flow<List<RecipeSummary>> = database.observe(*LISTED) { read(query, limit) }

    suspend fun read(query: RecipeQuery, limit: Int? = null): List<RecipeSummary> {
        val rule = query.cookbook?.let { id -> (cookbooks.get(id) ?: return emptyList()).rule }

        suspend fun ids() = dao.findIds(RecipeQueries.of(query, rule, "r.id"))
        return when {
            query.sort == RecipeSort.Name -> {
                val sorted = summariesOf(dao.find(RecipeQueries.of(query, rule))).sortedByName { it.name }
                if (limit != null) sorted.take(limit) else sorted
            }

            query.sort == RecipeSort.Random -> {
                inOrder(ids().shuffled(Random(query.seed.hashCode())), limit)
            }

            query.first.isNotEmpty() -> {
                val ids = ids()
                val found = ids.toSet()
                inOrder((query.first.filter { it in found } + ids).distinct(), limit)
            }

            else -> {
                summariesOf(dao.find(RecipeQueries.of(query, rule, limit = limit)))
            }
        }
    }

    /** For each recipe that a [search] found by more than its name, the line that says why. */
    suspend fun foundLines(ids: List<String>, search: String): Map<String, FoundLine> {
        if (RecipeQueries.words(search).isEmpty()) return emptyMap()
        val rows = dao.searchRows(ids)
        return withContext(Dispatchers.Default) {
            buildMap {
                for (row in rows) {
                    ensureActive()
                    row.lineWith(search)?.let { put(row.recipeId, it) }
                }
            }
        }
    }

    private suspend fun inOrder(ids: List<String>, limit: Int?): List<RecipeSummary> {
        val picked = if (limit != null) ids.take(limit) else ids
        val byId = summaries(picked)
        return picked.mapNotNull(byId::get)
    }

    suspend fun summaries(ids: Collection<String>): Map<String, RecipeSummary> = summariesOf(dao.recipes(ids)).associateBy { it.id }

    /** How many ingredients each recipe has. Those without any are left out. */
    fun ingredientCounts(ids: Collection<String>): Flow<Map<String, Int>> =
        database.observe("ingredient") { dao.ingredientCounts(ids).associate { it.recipeId to it.count } }

    fun count(): Flow<Int> = database.observe("recipe") { dao.count() }

    fun existing(ids: Set<String>): Flow<Set<String>> = database.observe("recipe") { dao.existing(ids) }

    fun recipe(id: String): Flow<Recipe?> = database.observe(*WHOLE) { get(id) }

    suspend fun photoIds(): Set<String> = dao.photoIds().toSet()

    suspend fun get(id: String): Recipe? = dao.rows(id)?.let { withContext(Dispatchers.Default) { it.toRecipe() } }

    suspend fun add(recipe: Recipe, id: String = UUID.randomUUID().toString()): String {
        val now = clock.instant()
        database.withTransaction { write(recipe.copy(id = id, createdAt = now, updatedAt = now), userUpdatedAt = now.toEpochMilli()) }
        return id
    }

    /** The rating, the favorite mark and the cooking history stay as they are stored. */
    suspend fun update(recipe: Recipe) =
        change(recipe.id) { stored ->
            recipe.copy(
                rating = stored.rating,
                isFavorite = stored.isFavorite,
                lastCooked = stored.lastCooked,
                createdAt = stored.createdAt,
            )
        }

    /** Starts from the recipe as it is stored at that moment, so nothing saved meanwhile is lost. */
    suspend fun change(id: String, transform: (Recipe) -> Recipe) =
        database.withTransaction {
            val stored = dao.rows(id) ?: throw AromaError.NotFound()
            write(transform(stored.toRecipe()).copy(updatedAt = clock.instant()), stored.recipe.userUpdatedAt)
        }

    /** Categories and tags that are new are created. */
    suspend fun file(id: String, organizers: Organizers) =
        change(id) { it.copy(categories = organizers.categories, tags = organizers.tags) }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        if (dao.setFavorite(id, favorite, clock.millis()) == 0) throw AromaError.NotFound()
    }

    /** [stars] from 1 to 5; 0 clears the rating. */
    suspend fun rate(id: String, stars: Int) {
        if (dao.setRating(id, stars.takeIf { it > 0 }?.toDouble(), clock.millis()) == 0) throw AromaError.NotFound()
    }

    fun timesCooked(id: String): Flow<Int> = database.observe("cooked") { dao.timesCooked(id) }

    /** Returns how often it has been cooked by now, or 0 if only the last of the earlier times is known. */
    suspend fun cooked(id: String): Int {
        val before = dao.recipe(id) ?: throw AromaError.NotFound()
        val now = clock.millis()
        dao.cook(CookedEntity(UUID.randomUUID().toString(), id, now), now)
        val times = dao.timesCooked(id)
        return if (times == 1 && before.lastCooked != null) 0 else times
    }

    suspend fun delete(id: String) = dao.delete(id)

    internal suspend fun write(recipe: Recipe, userUpdatedAt: Long) {
        val now = clock.millis()
        val filed =
            organizers.resolve(OrganizerType.Category, recipe.categories, now) +
                organizers.resolve(OrganizerType.Tag, recipe.tags, now) +
                organizers.resolve(OrganizerType.Tool, recipe.tools, now)
        dao.write(rowsOf(recipe, filed, userUpdatedAt))
    }

    private suspend fun summariesOf(rows: List<RecipeEntity>): List<RecipeSummary> {
        val filed = dao.filings(rows.map { it.id }).groupBy { it.recipeId }
        return withContext(Dispatchers.Default) { rows.map { it.toSummary(filed[it.id].orEmpty()) } }
    }

    private companion object {
        val LISTED = arrayOf("recipe", "recipe_organizer", "organizer", "recipe_search", "cookbook", "cookbook_recipe", "cooked")
        val WHOLE = arrayOf("recipe", "ingredient", "step", "recipe_note", "nutrition", "recipe_organizer", "organizer")
    }
}
