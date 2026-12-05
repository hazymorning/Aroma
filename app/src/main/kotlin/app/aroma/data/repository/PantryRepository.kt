package app.aroma.data.repository

import app.aroma.core.format.Pantry
import app.aroma.core.model.PantryFood
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.Staple
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.PantryNeedsEntity
import app.aroma.data.local.observe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.ConcurrentHashMap

/** Recipes parsed so far, [read] of [total]; usage rankings are final only once [isComplete]. */
data class PantryIndex(val recipes: List<PantryRecipe> = emptyList(), val read: Int = 0, val total: Int = 0) {
    val isComplete: Boolean get() = read >= total
}

/**
 * Ingredient needs per recipe for [Pantry] matching. Parsing is slow, so results are cached in the database
 * per recipe version and [FORMAT]; [fill] parses stale recipes in chunks while [index] updates.
 */
class PantryRepository(private val database: AromaDatabase, private val recipes: RecipeRepository) {
    private val dao = database.recipes()
    private val filling = Mutex()

    /** Decoded needs by recipe id and version, so unchanged rows are not decoded on every emission. */
    private val decoded = ConcurrentHashMap<String, Pair<Long, List<PantryNeed>>>()

    val index: Flow<PantryIndex> = database.observe("recipe", "pantry_needs", "recipe_organizer", "organizer") { read() }

    private suspend fun read(): PantryIndex {
        val summaries = recipes.read(RecipeQuery())
        val stored = dao.pantryNeeds().associateBy { it.recipeId }
        val versions = dao.versions().associate { it.id to it.updatedAt }
        return withContext(Dispatchers.Default) {
            val read =
                summaries.mapNotNull { summary ->
                    val row =
                        stored[summary.id]?.takeIf { it.format == FORMAT && it.recipeVersion == versions[summary.id] }
                            ?: return@mapNotNull null
                    PantryRecipe(summary, needsOf(row))
                }
            PantryIndex(read, read = read.size, total = summaries.size)
        }
    }

    /** Parses new, changed or outdated recipes in chunks so [index] shows progress. */
    suspend fun fill() =
        filling.withLock {
            val stored = dao.pantryNeeds().associateBy { it.recipeId }
            val stale =
                dao.versions().filter { version ->
                    val row = stored[version.id]
                    row == null || row.format != FORMAT || row.recipeVersion != version.updatedAt
                }
            stale.chunked(CHUNK).forEach { chunk ->
                val rows =
                    chunk.mapNotNull { version ->
                        val recipe = recipes.get(version.id) ?: return@mapNotNull null
                        val needs = withContext(Dispatchers.Default) { Pantry.needs(recipe) }
                        PantryNeedsEntity(version.id, FORMAT, recipe.updatedAt.toEpochMilli(), write(needs))
                    }
                dao.upsertPantryNeeds(rows)
            }
        }

    private fun needsOf(row: PantryNeedsEntity): List<PantryNeed> {
        decoded[row.recipeId]?.let { (version, needs) -> if (version == row.recipeVersion) return needs }
        return read(row.needs).also { decoded[row.recipeId] = row.recipeVersion to it }
    }

    companion object {
        /** Bump when parsing changes to re-parse every recipe. */
        const val FORMAT = 1

        private const val CHUNK = 100

        private val json = Json { ignoreUnknownKeys = true }
        private val Needs = ListSerializer(NeedRecord.serializer())

        /** JSON for [PantryNeedsEntity.needs]. */
        fun write(needs: List<PantryNeed>): String = json.encodeToString(Needs, needs.map(NeedRecord::of))

        /** Parses [write]'s output; empty if unreadable. */
        fun read(text: String): List<PantryNeed> =
            runCatching { json.decodeFromString(Needs, text).map { it.toNeed() } }.getOrDefault(emptyList())
    }

    @Serializable
    private data class NeedRecord(val label: String, val options: List<FoodRecord>, val optional: Boolean = false) {
        fun toNeed() = PantryNeed(label, options.map { it.toFood() }, optional)

        companion object {
            fun of(need: PantryNeed) = NeedRecord(need.label, need.options.map(FoodRecord::of), need.optional)
        }
    }

    @Serializable
    private data class FoodRecord(
        val label: String,
        val words: List<String>,
        val identity: List<String>,
        val staples: List<String> = emptyList(),
    ) {
        fun toFood() =
            PantryFood(
                label,
                words,
                identity,
                staples.mapNotNullTo(mutableSetOf()) { name ->
                    Staple.entries.firstOrNull {
                        it.name ==
                            name
                    }
                },
            )

        companion object {
            fun of(food: PantryFood) = FoodRecord(food.label, food.words, food.identity, food.staples.map { it.name })
        }
    }
}
