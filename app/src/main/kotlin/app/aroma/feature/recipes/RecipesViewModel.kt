package app.aroma.feature.recipes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.QUICK_MINUTES
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

/**
 * Search and filters for the recipe library, straight from the phone's recipes. [initial] lets other
 * screens open it pre-filtered, [cookbook] shows one cookbook's recipes; with [cookbooks], as on the
 * Recipes tab, the cookbooks come along.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class RecipesViewModel(
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    cookbooks: CookbookRepository? = null,
    initial: RecipeFilter = RecipeFilter(),
    private val cookbook: String? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecipesUiState(filter = initial))
    val state: StateFlow<RecipesUiState> = mutableState.asStateFlow()

    private val filter = MutableStateFlow(initial)
    private var randomSeed = UUID.randomUUID().toString()

    init {
        val all = organizers.organizers()
        viewModelScope.launch {
            all.collect { known -> mutableState.update { it.copy(categories = known.categories, tags = known.tags) } }
        }
        cookbooks?.let { books ->
            viewModelScope.launch { books.covers().collect { covers -> mutableState.update { it.copy(cookbooks = covers) } } }
        }
        // What is typed settles a moment before it is looked for; every other change is looked for at once.
        val typed =
            filter
                .map { it.query }
                .distinctUntilChanged()
                .debounce(SEARCH_SETTLE_MILLIS)
                .onStart { emit(initial.query) }
        viewModelScope.launch {
            combine(filter, typed, all) { filter, query, known -> queryOf(filter.copy(query = query), known) }
                .distinctUntilChanged()
                .flatMapLatest { query -> query?.let(recipes::recipes) ?: flowOf(emptyList()) }
                .collect { found -> mutableState.update { it.copy(recipes = found, isLoading = false) } }
        }
    }

    /** What [filter] asks for, with the names its meal goes by among [known]; null where nothing can match, as a meal nothing is filed under. */
    private fun queryOf(filter: RecipeFilter, known: Organizers): RecipeQuery? {
        val names = filter.meal?.namesIn(known)
        if (names != null && names.isEmpty()) return null
        return RecipeQuery(
            search = filter.query,
            favoritesOnly = filter.favoritesOnly,
            categories = filter.categories.map { it.id },
            tags = filter.tags.map { it.id },
            cookbook = cookbook,
            mealNames = names.orEmpty(),
            readyWithin = QUICK_MINUTES.takeIf { filter.quick },
            cookedBefore = LocalDate.now(clock).minusWeeks(LONG_AGO_WEEKS).takeIf { filter.longAgo },
            sort = filter.sort,
            seed = randomSeed,
        )
    }

    fun onQueryChange(text: String) = changeFilter { it.copy(query = text) }

    fun toggleFavorites() = changeFilter { it.copy(favoritesOnly = !it.favoritesOnly) }

    fun toggleQuick() = changeFilter { it.copy(quick = !it.quick) }

    fun toggleLongAgo() = changeFilter { it.copy(longAgo = !it.longAgo) }

    /** One meal at a time: choosing another replaces it, choosing it again clears it. */
    fun toggleMeal(meal: Meal) = changeFilter { it.copy(meal = meal.takeIf { _ -> it.meal != meal }) }

    fun toggleOrganizer(kind: OrganizerKind, organizer: Organizer) =
        changeFilter { filter ->
            fun Set<Organizer>.toggle(): Set<Organizer> {
                val present = any { it.id == organizer.id }
                return if (present) filterNot { it.id == organizer.id }.toSet() else this + organizer
            }
            when (kind) {
                OrganizerKind.Category -> filter.copy(categories = filter.categories.toggle())
                OrganizerKind.Tag -> filter.copy(tags = filter.tags.toggle())
            }
        }

    fun setSort(sort: RecipeSort) {
        if (sort == RecipeSort.Random) randomSeed = UUID.randomUUID().toString()
        changeFilter { it.copy(sort = sort) }
    }

    fun clearFilters() = changeFilter { RecipeFilter(query = it.query, sort = it.sort) }

    /** Clears the filters and puts the order back to the newest first, in one go; the search stays. */
    fun resetFilters() = changeFilter { RecipeFilter(query = it.query) }

    private fun changeFilter(change: (RecipeFilter) -> RecipeFilter) {
        val changed = filter.updateAndGet(change)
        mutableState.update { it.copy(filter = changed) }
    }

    private companion object {
        /** How long a recipe has not been cooked to count as cooked long ago. */
        const val LONG_AGO_WEEKS = 4L

        const val SEARCH_SETTLE_MILLIS = 150L
    }
}
