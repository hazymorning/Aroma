package app.aroma.data.repository

import androidx.room.withTransaction
import app.aroma.core.model.Filing
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.QUICK_MINUTES
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.CookbookRules
import app.aroma.data.local.CookedEntity
import app.aroma.data.local.FilingRow
import app.aroma.data.local.OrganizerType
import app.aroma.data.local.RecipeEntity
import app.aroma.data.local.RecipeQueries
import app.aroma.data.local.observe
import app.aroma.data.local.rowsOf
import app.aroma.data.local.searchRow
import app.aroma.data.local.toOrganizer
import app.aroma.data.local.toRecipe
import app.aroma.data.local.toSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.text.Collator
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

/**
 * The phone's recipes. Lists come straight from the database, filtered, searched and sorted there, and
 * follow every change as it is made. Content and what the user does with a recipe, rating, saving and
 * cooking it, change apart: each has its own time, so one never passes for the other.
 */
class RecipeRepository(private val database: AromaDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = database.recipes()
    private val organizers = database.organizers()
    private val cookbooks = database.cookbooks()

    /** The recipes [query] picks, in its order, the first [limit] where it is set; again whenever they change. */
    fun recipes(query: RecipeQuery = RecipeQuery(), limit: Int? = null): Flow<List<RecipeSummary>> =
        database.observe(*LISTED) { read(query, limit) }

    /** The recipes [query] picks, as they are now; see [recipes]. */
    suspend fun read(query: RecipeQuery, limit: Int? = null): List<RecipeSummary> {
        val cookbook = query.cookbook?.let { id -> cookbooks.get(id) ?: return emptyList() }
        val rule = cookbook?.let { CookbookRules.read(it.rule) }
        val rows = dao.recipes(RecipeQueries.of(query, rule))
        val filings = filingsOf(rows)
        return withContext(Dispatchers.Default) {
            val summaries = rows.map { it.summaryWith(filings[it.id].orEmpty()) }
            val sorted =
                when (query.sort) {
                    RecipeSort.Name -> summaries.sortedWith(compareBy(Collator.getInstance()) { it.name })

                    // The database's order is the same for the same recipes, so one seed shuffles them the same way.
                    RecipeSort.Random -> summaries.shuffled(Random(query.seed.hashCode()))

                    RecipeSort.Newest, RecipeSort.Rating, RecipeSort.LastMade -> summaries
                }
            if (limit != null) sorted.take(limit) else sorted
        }
    }

    /** The recipes [ids] that are there, as lists show them, by id. */
    suspend fun summaries(ids: Collection<String>): Map<String, RecipeSummary> {
        if (ids.isEmpty()) return emptyMap()
        val rows = ids.distinct().chunked(MAX_IDS).flatMap { dao.recipesOf(it) }
        val filings = filingsOf(rows)
        return withContext(Dispatchers.Default) { rows.associate { it.id to it.summaryWith(filings[it.id].orEmpty()) } }
    }

    /** How many ingredient lines the recipes [ids] have together. */
    suspend fun ingredientCount(ids: Collection<String>): Int = ids.distinct().chunked(MAX_IDS).sumOf { dao.ingredientCount(it) }

    /** The newest recipes. */
    fun recent(limit: Int = HOME_ROW): Flow<List<RecipeSummary>> = recipes(RecipeQuery(sort = RecipeSort.Newest), limit)

    /** A choice of recipes filed under [names] as category or tag, or of all recipes without names; new each [day]. */
    fun suggestions(names: List<String>, day: LocalDate, limit: Int = HOME_ROW): Flow<List<RecipeSummary>> =
        recipes(RecipeQuery(mealNames = names, sort = RecipeSort.Random, seed = day.toString()), limit)

    /** A choice of recipes ready in [minutes] or less, new each [day], in an order of the day of their own. */
    fun quick(day: LocalDate, minutes: Int = QUICK_MINUTES, limit: Int = HOME_ROW): Flow<List<RecipeSummary>> =
        recipes(RecipeQuery(readyWithin = minutes, sort = RecipeSort.Random, seed = "$day-quick"), limit)

    /** How many recipes there are. */
    fun count(): Flow<Int> = database.observe("recipe") { dao.count() }

    /** The recipe [id], again whenever it changes; null where there is none, or none any more. */
    fun recipe(id: String): Flow<Recipe?> = database.observe(*WHOLE) { get(id) }

    /** The photos the recipes show, by id. */
    suspend fun photoIds(): Set<String> = dao.photoIds().toSet()

    suspend fun get(id: String): Recipe? = dao.rows(id)?.let { withContext(Dispatchers.Default) { it.toRecipe() } }

    /**
     * Keeps [recipe] as a new recipe, made now, as [id] or else with a new id of its own; its id.
     * Categories, tags and tools just named are made.
     */
    suspend fun add(recipe: Recipe, id: String = UUID.randomUUID().toString()): String {
        val now = clock.instant()
        database.withTransaction { write(recipe.copy(id = id, createdAt = now, updatedAt = now), userUpdatedAt = now.toEpochMilli()) }
        return id
    }

    /** A new recipe with nothing but its [name]; its id. */
    suspend fun create(name: String): String = add(Recipe(id = "", name = name.trim()))

    /**
     * Saves [recipe]'s content as it is now, changed now. Categories, tags and tools just named are made.
     * What the user did with it, rating, saving and cooking it, stays as it is, whatever [recipe] says.
     */
    suspend fun update(recipe: Recipe) {
        database.withTransaction {
            val stored = dao.recipe(recipe.id) ?: throw AromaError.NotFound()
            val saved =
                recipe.copy(
                    rating = stored.rating,
                    isFavorite = stored.favorite,
                    lastCooked = stored.lastCooked?.let(Instant::ofEpochMilli),
                    createdAt = Instant.ofEpochMilli(stored.createdAt),
                    updatedAt = clock.instant(),
                )
            write(saved, stored.userUpdatedAt)
        }
    }

    /** Files the recipe [id] under [filing]'s categories and tags, the ones just named made; the filing as it is kept. */
    suspend fun file(id: String, filing: Filing): Filing =
        database.withTransaction {
            val stored = dao.rows(id) ?: throw AromaError.NotFound()
            val now = clock.millis()
            val recipe =
                stored.toRecipe().copy(
                    categories = organizers.resolve(OrganizerType.Category, filing.categories, now).map { it.toOrganizer() },
                    tags = organizers.resolve(OrganizerType.Tag, filing.tags, now).map { it.toOrganizer() },
                    updatedAt = Instant.ofEpochMilli(now),
                )
            write(recipe, stored.recipe.userUpdatedAt)
            Filing(recipe.categories, recipe.tags)
        }

    /** Gives the recipe [id] [photo], or none; the photo it had is left for the photo store to clear away. */
    suspend fun setPhoto(id: String, photo: Photo?) {
        if (dao.setPhoto(id, photo?.id, clock.millis()) == 0) throw AromaError.NotFound()
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        if (dao.setFavorite(id, favorite, clock.millis()) == 0) throw AromaError.NotFound()
    }

    /** Rates the recipe [stars] out of five, or with 0 takes the rating back. */
    suspend fun rate(id: String, stars: Int) {
        if (dao.setRating(id, stars.takeIf { it > 0 }?.toDouble(), clock.millis()) == 0) throw AromaError.NotFound()
    }

    /** Notes that the recipe [id] was cooked [at]. */
    suspend fun cooked(id: String, at: Instant = clock.instant()) {
        if (dao.recipe(id) == null) throw AromaError.NotFound()
        dao.cook(CookedEntity(UUID.randomUUID().toString(), id, at.toEpochMilli()), clock.millis())
    }

    suspend fun delete(id: String) = dao.delete(id)

    /**
     * Keeps [recipe] as a backup gives it, with its own id, times and what the user did with it, filed
     * under the categories, tags and tools of its names; [userUpdatedAt] is when the user last touched
     * it. Within the transaction of the restore.
     */
    internal suspend fun restore(recipe: Recipe, userUpdatedAt: Long) = write(recipe, userUpdatedAt)

    /** Writes [recipe] whole, within a transaction, filed under its organizers as they are made now. */
    private suspend fun write(recipe: Recipe, userUpdatedAt: Long) {
        val now = clock.millis()
        val filed =
            organizers.resolve(OrganizerType.Category, recipe.categories, now) +
                organizers.resolve(OrganizerType.Tag, recipe.tags, now) +
                organizers.resolve(OrganizerType.Tool, recipe.tools, now)
        val byType = filed.groupBy { it.type }
        val saved =
            recipe.copy(
                categories = byType[OrganizerType.Category].orEmpty().map { it.toOrganizer() },
                tags = byType[OrganizerType.Tag].orEmpty().map { it.toOrganizer() },
                tools = byType[OrganizerType.Tool].orEmpty().map { it.toOrganizer() },
            )
        dao.write(rowsOf(saved, filed, userUpdatedAt), searchRow(saved))
    }

    /** The categories and tags of [rows], by recipe: all of them at once for a long list, as a list of ids has a limit. */
    private suspend fun filingsOf(rows: List<RecipeEntity>): Map<String, List<FilingRow>> {
        if (rows.isEmpty()) return emptyMap()
        val filings = if (rows.size <= MAX_IDS) dao.filingsOf(rows.map { it.id }) else dao.filings()
        return filings.groupBy { it.recipeId }
    }

    private fun RecipeEntity.summaryWith(filing: List<FilingRow>): RecipeSummary =
        toSummary(
            categories = filing.filter { it.type == OrganizerType.Category }.map { Organizer(it.id, it.name) },
            tags = filing.filter { it.type == OrganizerType.Tag }.map { Organizer(it.id, it.name) },
        )

    companion object {
        /** What the rows of Home show. */
        const val HOME_ROW = 12

        /** Fewer ids than a query takes at once. */
        internal const val MAX_IDS = 900

        /** The tables a list of recipes reads. */
        private val LISTED = arrayOf("recipe", "recipe_organizer", "organizer", "recipe_search", "cookbook", "cookbook_recipe")

        /** The tables a whole recipe reads. */
        private val WHOLE = arrayOf("recipe", "ingredient", "step", "recipe_note", "nutrition", "recipe_organizer", "organizer")
    }
}
