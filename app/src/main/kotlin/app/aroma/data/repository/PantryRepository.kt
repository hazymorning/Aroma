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

/**
 * The recipes as the pantry reads them, [read] of [total] while the index fills. [isComplete] once every
 * recipe has been read, so that what is most used among them is known.
 */
data class PantryIndex(val recipes: List<PantryRecipe> = emptyList(), val read: Int = 0, val total: Int = 0) {
    val isComplete: Boolean get() = read >= total
}

/**
 * What every recipe asks for, to hold what the user has at hand against (see [Pantry]). Reading a
 * recipe's lines takes a moment, so what each recipe asks for is kept in the database with the version
 * of the recipe it was read from, and read anew only once the recipe changed or the way of reading
 * lines did ([FORMAT]). [fill] reads what is missing, a few recipes at a time, and [index] fills as it does.
 */
class PantryRepository(private val database: AromaDatabase, private val recipes: RecipeRepository) {
    private val dao = database.recipes()
    private val filling = Mutex()

    /** What was read last, by recipe and version, so a recipe is decoded once while it stays the same. */
    private val decoded = ConcurrentHashMap<String, Pair<Long, List<PantryNeed>>>()

    /** The index, again whenever the recipes or what is read of them change. */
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

    /** Reads every recipe whose lines are not read yet, or changed since, a few at a time. */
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
        /** The way lines are read: a new one reads every recipe anew. */
        const val FORMAT = 1

        private const val CHUNK = 100

        private val json = Json { ignoreUnknownKeys = true }
        private val Needs = ListSerializer(NeedRecord.serializer())

        /** What a recipe asks for, as the database keeps it. */
        fun write(needs: List<PantryNeed>): String = json.encodeToString(Needs, needs.map(NeedRecord::of))

        /** What [text], written by [write], says a recipe asks for; nothing where it cannot be read. */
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
