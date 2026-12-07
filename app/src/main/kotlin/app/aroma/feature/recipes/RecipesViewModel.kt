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

/** [cookbook] limits the library to one cookbook, which [showCookbook] changes; [cookbooks] adds the cookbook shelf. */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class RecipesViewModel(
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    cookbooks: CookbookRepository? = null,
    initial: RecipeFilter = RecipeFilter(),
    cookbook: String? = null,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(RecipesUiState(filter = initial))
    val state: StateFlow<RecipesUiState> = mutableState.asStateFlow()

    private val filter = MutableStateFlow(initial)
    private val inCookbook = MutableStateFlow(cookbook)
    private var randomSeed = UUID.randomUUID().toString()

    init {
        val all = organizers.organizers()
        viewModelScope.launch {
            all.collect { known -> mutableState.update { it.copy(categories = known.categories, tags = known.tags) } }
        }
        cookbooks?.let { books ->
            viewModelScope.launch { books.covers().collect { covers -> mutableState.update { it.copy(cookbooks = covers) } } }
        }
        // Debounce typing only; other filter changes apply immediately.
        val typed =
            filter
                .map { it.query }
                .distinctUntilChanged()
                .debounce(SEARCH_SETTLE_MILLIS)
                .onStart { emit(initial.query) }
        viewModelScope.launch {
            combine(filter, typed, all, inCookbook) { filter, query, known, book -> queryOf(filter.copy(query = query), known, book) }
                .distinctUntilChanged()
                .flatMapLatest { query -> query?.let(recipes::recipes) ?: flowOf(emptyList()) }
                .collect { found -> mutableState.update { it.copy(recipes = found, isLoading = false) } }
        }
    }

    /** Null when nothing can match, such as a meal no recipe is filed under. */
    private fun queryOf(filter: RecipeFilter, known: Organizers, cookbook: String?): RecipeQuery? {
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

    /** Shows another cookbook, loading afresh. */
    fun showCookbook(id: String) {
        if (inCookbook.value == id) return
        mutableState.update { it.copy(recipes = emptyList(), isLoading = true) }
        inCookbook.value = id
    }

    fun onQueryChange(text: String) = changeFilter { it.copy(query = text) }

    fun toggleFavorites() = changeFilter { it.copy(favoritesOnly = !it.favoritesOnly) }

    fun toggleQuick() = changeFilter { it.copy(quick = !it.quick) }

    fun toggleLongAgo() = changeFilter { it.copy(longAgo = !it.longAgo) }

    /** Single choice: another meal replaces it, the same one clears it. */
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

    /** Like [clearFilters] but also resets the sort; the search stays. */
    fun resetFilters() = changeFilter { RecipeFilter(query = it.query) }

    private fun changeFilter(change: (RecipeFilter) -> RecipeFilter) {
        val changed = filter.updateAndGet(change)
        mutableState.update { it.copy(filter = changed) }
    }

    private companion object {
        const val LONG_AGO_WEEKS = 4L

        const val SEARCH_SETTLE_MILLIS = 150L
    }
}
