package app.aroma.data.repository

import app.aroma.core.format.Pantry
import app.aroma.core.model.PantryFood
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.Staple
import app.aroma.data.AromaError
import app.aroma.data.JsonCache
import app.aroma.data.attempt
import app.aroma.data.isConnectivity
import app.aroma.data.network.ServerConnection
import app.aroma.data.remote.dto.RecipeDto
import app.aroma.data.remote.dto.RecipeSummaryDto
import app.aroma.data.remote.toModel
import app.aroma.data.remote.toSummary
import app.aroma.data.session.Session
import app.aroma.data.session.SessionManager
import app.aroma.data.toAromaError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * The recipes as the pantry reads them, [read] of [total] while the index fills; [total] is null until Mealie
 * has listed them. [isLoaded] once what the phone keeps has been read; [isComplete] once every recipe Mealie
 * lists has been read at least once, so that what is most used among them is known; [isOffline] while Mealie
 * is out of reach.
 */
data class PantryIndex(
    val recipes: List<PantryRecipe> = emptyList(),
    val read: Int = 0,
    val total: Int? = null,
    val isLoaded: Boolean = false,
    val isComplete: Boolean = false,
    val isOffline: Boolean = false,
    val error: AromaError? = null,
) {
    val isReading: Boolean get() = total != null && read < total
}

/**
 * What every recipe asks for, read once and kept current, to hold what the user has at hand against (see
 * [Pantry]). Mealie lists no ingredients with its recipes, so each recipe is read from its own copy: the one the
 * phone keeps where it is still current, or else Mealie's, which the phone keeps from then on. Only what the
 * pantry needs of each is kept here, for the session it was read for, and in the phone's cache, so a new start
 * does not read every recipe again. A new way of reading the lines ([FORMAT]) reads them all anew.
 */
class PantryRepository(
    private val sessions: SessionManager,
    private val recipes: RecipeRepository,
    private val cache: JsonCache,
    private val connection: ServerConnection,
) {
    private val state = MutableStateFlow(PantryIndex())

    /** The index of the session last read for, as it fills. */
    val index: StateFlow<PantryIndex> = state.asStateFlow()

    private val reading = Mutex()

    @Volatile
    private var entries: List<Entry> = emptyList()

    @Volatile
    private var readFor: Session? = null

    /**
     * Reads what has changed since the last time: the recipes Mealie lists now, each new or changed one from its
     * copy, a few at a time, the index filling as they come. Out of reach, the index stays as the phone has it.
     */
    suspend fun refresh() =
        reading.withLock {
            val session = sessions.current ?: return@withLock
            load(session)
            val listing =
                try {
                    connection.whileReachable { recipes.listAll() }
                } catch (error: Throwable) {
                    val failure = error.toAromaError()
                    state.update { it.copy(isOffline = failure.isConnectivity, error = failure.takeUnless { failure.isConnectivity }) }
                    return@withLock
                }
            val known = entries.associateBy { it.summary.id }
            val kept = listing.mapNotNull { listed -> known[listed.id]?.takeIf { it.summary.updatedAt == listed.updatedAt } }
            val keptIds = kept.mapTo(mutableSetOf()) { it.summary.id }
            val stale = listing.filter { it.id !in keptIds }
            val order = listing.withIndex().associate { (index, listed) -> listed.id to index }
            var read = kept
            publish(session, read, total = listing.size, readCount = kept.size)
            stale.chunked(PARALLEL).forEachIndexed { chunk, part ->
                val fetched =
                    coroutineScope {
                        part.map { listed -> async { attempt { recipes.copy(listed.slug, listed.updatedAt) }.getOrNull() } }.awaitAll()
                    }
                read = (read + withContext(Dispatchers.Default) { fetched.filterNotNull().map(::entry) }).sortedBy { order[it.summary.id] }
                publish(session, read, total = listing.size, readCount = kept.size + (chunk + 1) * PARALLEL)
            }
            if (sessions.current?.token == session.token) {
                cache.write(KEY, IndexCopy.serializer(), IndexCopy(FORMAT, read))
            }
        }

    /** Forgets the index, as signing out forgets everything of the account's. */
    fun forget() {
        entries = emptyList()
        readFor = null
        state.value = PantryIndex()
    }

    /**
     * What the phone keeps for [session], once: the index cached last time, or, where there is none in this
     * [FORMAT], every copy the phone keeps of a recipe, read anew.
     */
    private suspend fun load(session: Session) {
        if (readFor == session) return
        readFor = session
        val cached = cache.read(KEY, IndexCopy.serializer())?.takeIf { it.format == FORMAT }?.recipes
        entries = cached ?: withContext(Dispatchers.Default) { recipes.copies().map(::entry) }
        // Only a whole reading is kept in the cache: what it holds is complete, the copies of recipes opened so far are not.
        state.value =
            PantryIndex(
                recipes = withContext(Dispatchers.Default) { entries.map { it.toModel(session.serverUrl) } },
                isLoaded = true,
                isComplete = cached != null,
            )
    }

    private suspend fun publish(session: Session, read: List<Entry>, total: Int, readCount: Int) {
        if (sessions.current?.token != session.token) return
        entries = read
        val models = withContext(Dispatchers.Default) { read.map { it.toModel(session.serverUrl) } }
        val complete = state.value.isComplete || readCount >= total
        state.value = PantryIndex(models, read = readCount.coerceAtMost(total), total = total, isLoaded = true, isComplete = complete)
    }

    private fun entry(recipe: RecipeDto): Entry = Entry(recipe.toSummary(), Pantry.needs(recipe.toModel(serverUrl = "")).map(NeedCopy::of))

    /** A recipe as the index keeps it: Mealie's summary, to show it, and what it asks for. */
    @Serializable
    private data class Entry(val summary: RecipeSummaryDto, val needs: List<NeedCopy>) {
        fun toModel(serverUrl: String) = PantryRecipe(summary.toModel(serverUrl), needs.map { it.toModel() }, summary.updatedAt)
    }

    @Serializable
    private data class NeedCopy(val label: String, val options: List<FoodCopy>, val optional: Boolean = false) {
        fun toModel() = PantryNeed(label, options.map { it.toModel() }, optional)

        companion object {
            fun of(need: PantryNeed) = NeedCopy(need.label, need.options.map(FoodCopy::of), need.optional)
        }
    }

    @Serializable
    private data class FoodCopy(
        val label: String,
        val words: List<String>,
        val identity: List<String>,
        val staples: List<String> = emptyList(),
    ) {
        fun toModel() =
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
            fun of(food: PantryFood) = FoodCopy(food.label, food.words, food.identity, food.staples.map { it.name })
        }
    }

    @Serializable
    private data class IndexCopy(val format: Int, val recipes: List<Entry>)

    private companion object {
        const val KEY = "pantry-index"

        /** The way lines are read: a new one reads every recipe anew. */
        const val FORMAT = 1

        const val PARALLEL = 4
    }
}
