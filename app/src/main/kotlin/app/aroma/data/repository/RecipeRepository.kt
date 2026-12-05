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
 * Content and user actions (rating, favorite, cooking) have separate timestamps, [RecipeEntity.updatedAt]
 * and [RecipeEntity.userUpdatedAt], so a change to one never passes for a change to the other.
 */
class RecipeRepository(private val database: AromaDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = database.recipes()
    private val organizers = database.organizers()
    private val cookbooks = database.cookbooks()

    fun recipes(query: RecipeQuery = RecipeQuery(), limit: Int? = null): Flow<List<RecipeSummary>> =
        database.observe(*LISTED) { read(query, limit) }

    /** One-shot version of [recipes]. */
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

                    // The SQL order is deterministic, so the same seed gives the same shuffle.
                    RecipeSort.Random -> summaries.shuffled(Random(query.seed.hashCode()))

                    RecipeSort.Newest, RecipeSort.Rating, RecipeSort.LastMade -> summaries
                }
            if (limit != null) sorted.take(limit) else sorted
        }
    }

    /** Summaries by id; missing ids are left out. */
    suspend fun summaries(ids: Collection<String>): Map<String, RecipeSummary> {
        if (ids.isEmpty()) return emptyMap()
        val rows = ids.distinct().chunked(MAX_IDS).flatMap { dao.recipesOf(it) }
        val filings = filingsOf(rows)
        return withContext(Dispatchers.Default) { rows.associate { it.id to it.summaryWith(filings[it.id].orEmpty()) } }
    }

    suspend fun ingredientCount(ids: Collection<String>): Int = ids.distinct().chunked(MAX_IDS).sumOf { dao.ingredientCount(it) }

    fun recent(limit: Int = HOME_ROW): Flow<List<RecipeSummary>> = recipes(RecipeQuery(sort = RecipeSort.Newest), limit)

    /** Random picks filed under [names], or from all recipes if empty; the order changes each [day]. */
    fun suggestions(names: List<String>, day: LocalDate, limit: Int = HOME_ROW): Flow<List<RecipeSummary>> =
        recipes(RecipeQuery(mealNames = names, sort = RecipeSort.Random, seed = day.toString()), limit)

    /** Random picks ready within [minutes], seeded apart from [suggestions] so the rows differ. */
    fun quick(day: LocalDate, minutes: Int = QUICK_MINUTES, limit: Int = HOME_ROW): Flow<List<RecipeSummary>> =
        recipes(RecipeQuery(readyWithin = minutes, sort = RecipeSort.Random, seed = "$day-quick"), limit)

    fun count(): Flow<Int> = database.observe("recipe") { dao.count() }

    fun recipe(id: String): Flow<Recipe?> = database.observe(*WHOLE) { get(id) }

    suspend fun photoIds(): Set<String> = dao.photoIds().toSet()

    suspend fun get(id: String): Recipe? = dao.rows(id)?.let { withContext(Dispatchers.Default) { it.toRecipe() } }

    /** Saves [recipe] as new under [id] and returns the id; new organizers are created. */
    suspend fun add(recipe: Recipe, id: String = UUID.randomUUID().toString()): String {
        val now = clock.instant()
        database.withTransaction { write(recipe.copy(id = id, createdAt = now, updatedAt = now), userUpdatedAt = now.toEpochMilli()) }
        return id
    }

    /** Creates an empty recipe and returns its id. */
    suspend fun create(name: String): String = add(Recipe(id = "", name = name.trim()))

    /** Saves the content only; rating, favorite and cooking history stay as stored. */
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

    /** Creates new organizers as needed and returns the filing as stored. */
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

    /** The old photo file is left for the photo store's cleanup. */
    suspend fun setPhoto(id: String, photo: Photo?) {
        if (dao.setPhoto(id, photo?.id, clock.millis()) == 0) throw AromaError.NotFound()
    }

    suspend fun setFavorite(id: String, favorite: Boolean) {
        if (dao.setFavorite(id, favorite, clock.millis()) == 0) throw AromaError.NotFound()
    }

    /** [stars] from 1 to 5; 0 clears the rating. */
    suspend fun rate(id: String, stars: Int) {
        if (dao.setRating(id, stars.takeIf { it > 0 }?.toDouble(), clock.millis()) == 0) throw AromaError.NotFound()
    }

    suspend fun cooked(id: String, at: Instant = clock.instant()) {
        if (dao.recipe(id) == null) throw AromaError.NotFound()
        dao.cook(CookedEntity(UUID.randomUUID().toString(), id, at.toEpochMilli()), clock.millis())
    }

    suspend fun delete(id: String) = dao.delete(id)

    /** Writes [recipe] as given, ids and timestamps included; call within the restore's transaction. */
    internal suspend fun restore(recipe: Recipe, userUpdatedAt: Long) = write(recipe, userUpdatedAt)

    /** Call within a transaction; resolves the organizers, creating missing ones. */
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

    /** Long lists load all filings, since an id list is capped at [MAX_IDS]. */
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
        /** Recipes per Home row. */
        const val HOME_ROW = 12

        /** Stays under SQLite's limit of 999 bound parameters. */
        internal const val MAX_IDS = 900

        /** Tables observed for recipe lists. */
        private val LISTED = arrayOf("recipe", "recipe_organizer", "organizer", "recipe_search", "cookbook", "cookbook_recipe")

        /** Tables observed for a full recipe. */
        private val WHOLE = arrayOf("recipe", "ingredient", "step", "recipe_note", "nutrition", "recipe_organizer", "organizer")
    }
}
