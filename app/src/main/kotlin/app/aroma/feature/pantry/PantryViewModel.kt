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

/** What the pantry's page says in a message. */
sealed interface PantryEvent {
    /** Every ingredient was taken off; [before] can come back. */
    data class Cleared(val before: List<String>) : PantryEvent
}

/**
 * What the user has at hand and the recipes it goes into, as they tap it: each change holds it against every
 * recipe at once, off the main thread, the newest change only. What they have holds for the day, also across
 * a new start, and the recipes not read yet, or changed since, are read as the page shows.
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

    /** The foods offered before anything is typed, and the staples they were chosen without; see [offeredOf]. */
    @Volatile
    private var offered: Pair<Set<Staple>, List<String>>? = null

    /** The recipes as the pantry read them last, for what is typed to be looked up in. */
    @Volatile
    private var latest = PantryIndex()

    /** The vocabulary last worked out, and what it was worked out of: it changes only with the recipes or the staples. */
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
        // Whenever a recipe is not read yet, or changed since, it is read: at once, and again as long as
        // recipes come or change, also while it reads.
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
                // The field's text is always the one typed last: a state worked out for an earlier one never takes it back.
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
        // What is most used is known once every recipe has been read.
        val settled = known.loaded && index.isComplete
        val offered = offeredOf(vocabulary, choices.staples, settled)
        val words =
            if (choices.query.isBlank()) {
                // What was typed, and is none of the words offered, comes first; the offered ones keep their places.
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
     * The foods offered before anything is typed: the most used, once that is known, and from then on in the
     * places they first stood, as long as the page is open, also as recipes change meanwhile. Chosen or not, a
     * food keeps its place, so a tap changes it where it stands. Other staples offer others anew.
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

    /** What is typed, shown at once; the words offered for it follow as they are worked out. */
    fun onQueryChange(text: String) {
        query.value = text
        mutableState.update { it.copy(query = text) }
    }

    /**
     * Takes what was typed. Several foods at once where it names several; else the food it names where the
     * recipes know it, the first one offered for it where they know none of that name, or the words as typed.
     */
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
        // The field empties first, so the page never shows what is taken with the words still offered for it.
        onQueryChange("")
        have.update { current -> current + chosen.filter { name -> current.none { Pantry.sameFood(it, name) } } }
    }

    /**
     * Says the user has [name] at hand, or no longer, as a word tapped does. A word taken while something is
     * typed is what was being typed for, so the field starts over for the next one.
     */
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

    /** Only recipes of [meal], a kind of dish; all of them with null. */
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

        /** How many foods to offer before anything is typed, and while something is. */
        const val QUICK_PICKS = 12
        const val OFFERED = 8
    }
}
