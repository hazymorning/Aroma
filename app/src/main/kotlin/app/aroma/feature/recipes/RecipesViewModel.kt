package app.aroma.feature.recipes

import app.aroma.core.model.LONG_AGO_WEEKS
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
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class RecipesViewModel(private val recipes: RecipeRepository, organizers: OrganizerRepository, cookbooks: CookbookRepository) :
    AromaViewModel<Nothing>() {
    private val mutableState = MutableStateFlow(RecipesUiState())
    private var randomSeed = UUID.randomUUID().toString()

    private val filters = mutableState.map { it.filter }.distinctUntilChanged()
    private val typed = filters.map { it.query }.distinctUntilChanged().settled()
    private val known = organizers.organizers().onEach { all -> mutableState.update { it.copy(organizers = all) } }
    private val covers =
        combine(cookbooks.covers(), cookbooks.savedCover()) { all, saved ->
            mutableState.update { it.copy(cookbooks = all, saved = saved) }
        }

    val state: StateFlow<RecipesUiState> =
        mutableState.fedBy(
            // The recipes wait for the covers, since those decide where the shelf stands among them.
            combine(filters, typed, known, days(), covers) { filter, text, known, today, _ ->
                val settled = filter.copy(query = text)
                settled.narrows to queryOf(settled, known, today)
            }.distinctUntilChanged()
                .flatMapLatest { (narrows, query) ->
                    recipes.recipes(query).onEach { found ->
                        val lines = recipes.foundLines(found.map { it.id }, query.search)
                        mutableState.update {
                            it.copy(
                                recipes = found,
                                foundBy = lines,
                                isLoading = false,
                                isEmptyLibrary = found.isEmpty() && !narrows,
                                isSingleRecipe = found.size == 1 && !narrows,
                            )
                        }
                    }
                },
        )

    private fun queryOf(filter: RecipeFilter, known: Organizers, today: LocalDate): RecipeQuery =
        (filter.meal?.recipesIn(known) ?: RecipeQuery()).copy(
            search = filter.query,
            favoritesOnly = filter.favoritesOnly,
            categories = filter.organizers.categories.map { it.id },
            tags = filter.organizers.tags.map { it.id },
            readyWithin = QUICK_MINUTES.takeIf { filter.quick },
            cookedBefore = today.minusWeeks(LONG_AGO_WEEKS).takeIf { filter.longAgo },
            sort = filter.sort,
            seed = randomSeed,
        )

    fun onQueryChange(text: String) = changeFilter { it.copy(query = text) }

    fun chooseMeal(meal: Meal?) = changeFilter { it.copy(meal = meal) }

    fun setFavoritesOnly(on: Boolean) = changeFilter { it.copy(favoritesOnly = on) }

    fun toggleQuick() = changeFilter { it.copy(quick = !it.quick) }

    fun toggleLongAgo() = changeFilter { it.copy(longAgo = !it.longAgo) }

    fun toggleOrganizer(kind: OrganizerKind, organizer: Organizer) =
        changeFilter { filter ->
            val chosen = filter.organizers
            val isChosen = chosen.of(kind).any(organizer::sameAs)
            filter.copy(organizers = if (isChosen) chosen.without(kind, organizer::sameAs) else chosen.with(kind, listOf(organizer)))
        }

    /** Choosing the random order shuffles anew; it then stays until another order is chosen. */
    fun setSort(sort: RecipeSort) {
        if (sort == RecipeSort.Random) randomSeed = UUID.randomUUID().toString()
        changeFilter { it.copy(sort = sort) }
    }

    /** The search and the order stay. */
    fun clearFilters() = changeFilter { RecipeFilter(query = it.query, sort = it.sort) }

    private fun changeFilter(change: (RecipeFilter) -> RecipeFilter) = mutableState.update { it.copy(filter = change(it.filter)) }
}

/** What is filed under this meal; nothing at all while no category or tag is called like it. */
internal fun Meal.recipesIn(known: Organizers): RecipeQuery {
    val names = namesIn(known)
    return if (names.isEmpty()) RecipeQuery(ids = emptyList()) else RecipeQuery(mealNames = names)
}
