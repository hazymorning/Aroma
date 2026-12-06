package app.aroma.feature.pantry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.format.Pantry
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizers
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.PantryWord
import app.aroma.core.model.Staple
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.PantryIndex
import app.aroma.data.repository.PantryRepository
import app.aroma.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

sealed interface PantryEvent {
    /** [before] allows undo. */
    data class Cleared(val before: List<String>) : PantryEvent
}

/**
 * Matches the pantry against every recipe off the main thread, keeping only the newest result.
 * The pantry persists until the day ends, and new or changed recipes are indexed while the page shows.
 */
class PantryViewModel(
    private val pantry: PantryRepository,
    organizers: OrganizerRepository,
    private val settings: SettingsRepository,
    private val saved: SavedStateHandle,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val have = MutableStateFlow(saved.get<ArrayList<String>>(HAVE)?.toList().orEmpty())
    private val query = MutableStateFlow("")
    private val meal = MutableStateFlow(saved.get<String>(MEAL)?.let { name -> Meal.entries.firstOrNull { it.name == name } })
    private val staples = settings.settings.map { it.staples }.distinctUntilChanged()
    private val organizers = organizers.organizers()

    private val mutableState = MutableStateFlow(PantryUiState())
    val state: StateFlow<PantryUiState> = mutableState.asStateFlow()

    private val outbox = Channel<PantryEvent>(Channel.BUFFERED)
    val events: Flow<PantryEvent> = outbox.receiveAsFlow()

    /** Offered foods and the staples they were computed for; see [offeredOf]. */
    @Volatile
    private var offered: Pair<Set<Staple>, List<String>>? = null

    /** Latest index, for resolving typed input in [add]. */
    @Volatile
    private var latest = PantryIndex()

    /** Cached with its inputs, since it changes only with the recipes or the staples. */
    @Volatile
    private var vocabulary: Triple<List<PantryRecipe>, Set<Staple>, List<PantryWord>>? = null

    init {
        viewModelScope.launch {
            if (saved.get<ArrayList<String>>(HAVE) == null) {
                val kept = settings.settings.first().pantryOn(LocalDate.now(clock))
                if (have.value.isEmpty()) have.value = kept
            }
            have.drop(1).collect { picks ->
                saved[HAVE] = ArrayList(picks)
                settings.setPantry(picks, LocalDate.now(clock))
            }
        }
        observe()
        // Index new or changed recipes, and run again for changes that arrive mid-fill.
        viewModelScope.launch {
            pantry.index
                .filter { !it.isComplete }
                .conflate()
                .collect { pantry.fill() }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe() {
        val choices = combine(have, query, meal, staples) { have, query, meal, staples -> Choices(have, query, meal, staples) }
        val known =
            combine(pantry.index.onEach { latest = it }, organizers.onStart { emit(Organizers()) }) { index, organizers ->
                Known(index, organizers, index.recipes.filter { it.summary.isFavorite }.mapTo(mutableSetOf()) { it.summary.id })
            }
        viewModelScope.launch {
            combine(choices, known) { choices, known -> choices to known }
                .mapLatest { (choices, known) -> stateOf(choices, known) }
                .flowOn(Dispatchers.Default)
                // Keep the latest typed text so a state computed for older input never reverts the field.
                .collect { mutableState.value = it.copy(query = query.value) }
        }
    }

    private fun stateOf(choices: Choices, known: Known): PantryUiState {
        val index = known.index
        val all = index.recipes
        val filed =
            Meal.entries.filter { meal ->
                meal.namesIn(known.organizers).let { names ->
                    names.isNotEmpty() &&
                        all.any { it.filedUnder(names) }
                }
            }
        val names = choices.meal?.namesIn(known.organizers)
        val pool = if (names == null) all else all.filter { it.filedUnder(names) }
        val vocabulary = vocabularyOf(all, choices.staples)
        // Usage counts are final only once every recipe is indexed.
        val settled = known.loaded && index.isComplete
        val offered = offeredOf(vocabulary, choices.staples, settled)
        val words =
            if (choices.query.isBlank()) {
                // Typed extras go first so the offered words keep their positions.
                val typed = choices.have.filter { name -> offered.orEmpty().none { Pantry.sameFood(it, name) } }
                typed.map { OfferedFood(it, chosen = true) } +
                    offered.orEmpty().map { name -> OfferedFood(name, chosen = choices.have.any { Pantry.sameFood(it, name) }) }
            } else {
                Pantry.suggestions(vocabulary, choices.query, choices.have, OFFERED).map { OfferedFood(it.name, chosen = false) }
            }
        return PantryUiState(
            have = choices.have,
            query = choices.query,
            words = words,
            isGathering = choices.query.isBlank() && offered == null,
            meals = filed,
            meal = choices.meal,
            matches = Pantry.matches(pool, choices.have, choices.staples, known.saved),
            staples = choices.staples,
            recipes = index.total,
            read = index.read,
            total = index.total,
            isLoaded = known.loaded,
        )
    }

    /**
     * The most used foods, frozen once known so taps toggle words in place even as recipes change.
     * Recomputed only when the staples change; null until every recipe is indexed.
     */
    private fun offeredOf(vocabulary: List<PantryWord>, staples: Set<Staple>, settled: Boolean): List<String>? {
        offered?.let { (forStaples, names) -> if (forStaples == staples) return names }
        if (!settled) return null
        return vocabulary.take(QUICK_PICKS).map { it.name }.also { offered = staples to it }
    }

    private fun vocabularyOf(recipes: List<PantryRecipe>, staples: Set<Staple>): List<PantryWord> {
        vocabulary?.let { (forRecipes, forStaples, words) -> if (forRecipes === recipes && forStaples == staples) return words }
        return Pantry.vocabulary(recipes, staples).also { vocabulary = Triple(recipes, staples, it) }
    }

    private fun PantryRecipe.filedUnder(names: List<String>): Boolean = (summary.categories + summary.tags).any { it.name in names }

    /** Updates the field immediately; suggestions follow asynchronously. */
    fun onQueryChange(text: String) {
        query.value = text
        mutableState.update { it.copy(query = text) }
    }

    /** A single typed food resolves to a known food, then the top suggestion, then the raw text. */
    fun add() {
        val typed = query.value.trim()
        if (typed.isEmpty()) return
        val words = vocabularyOf(latest.recipes, state.value.staples)
        val parts = Pantry.parse(typed, words)
        val chosen =
            parts
                .singleOrNull()
                ?.let { part ->
                    words.firstOrNull { Pantry.sameFood(it.name, part) }?.name
                        ?: Pantry.suggestions(words, typed, have.value, 1).firstOrNull()?.name
                        ?: part
                }?.let(::listOf) ?: parts
        // Clear the field first so the added food never shows next to its own suggestions.
        onQueryChange("")
        have.update { current -> current + chosen.filter { name -> current.none { Pantry.sameFood(it, name) } } }
    }

    /** Picking a word while typing completes the entry, so the field clears for the next one. */
    fun toggle(name: String) {
        val taking = have.value.none { Pantry.sameFood(it, name) }
        if (taking) onQueryChange("")
        have.update { current -> if (taking) current + name else current.filterNot { Pantry.sameFood(it, name) } }
    }

    fun clear() {
        val before = have.value
        if (before.isEmpty()) return
        have.value = emptyList()
        viewModelScope.launch { outbox.send(PantryEvent.Cleared(before)) }
    }

    fun restore(before: List<String>) {
        have.value = before
    }

    /** Null shows all kinds of dish. */
    fun chooseMeal(meal: Meal?) {
        this.meal.value = meal
        saved[MEAL] = meal?.name
    }

    fun toggleStaple(staple: Staple) {
        val now = state.value.staples
        viewModelScope.launch { settings.setStaples(if (staple in now) now - staple else now + staple) }
    }

    fun resetStaples() {
        viewModelScope.launch { settings.setStaples(Staple.DEFAULT) }
    }

    private data class Choices(
        val have: List<String>,
        val query: String,
        val meal: Meal?,
        val staples: Set<Staple>,
    )

    private data class Known(
        val index: PantryIndex,
        val organizers: Organizers,
        val saved: Set<String>,
        val loaded: Boolean = true,
    )

    private companion object {
        const val HAVE = "have"
        const val MEAL = "meal"

        /** Foods offered before typing ([QUICK_PICKS]) and as suggestions while typing ([OFFERED]). */
        const val QUICK_PICKS = 12
        const val OFFERED = 8
    }
}
