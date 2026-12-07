package app.aroma.feature.mealplan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Recipe search inside the "plan a meal" sheet, with no [query] while the sheet is closed; without [hasRecipes]
 * there is nothing to search yet.
 */
data class PlanSearchState(
    val query: String? = null,
    val results: List<RecipeSummary> = emptyList(),
    val isLoading: Boolean = false,
    val hasRecipes: Boolean = true,
)

sealed interface MealPlanEvent {
    data class AddedToList(val listName: String) : MealPlanEvent

    /** Asks to offer the ingredients of the recipe just planned. */
    data class Planned(val date: LocalDate, val recipe: RecipeSummary) : MealPlanEvent

    /** [count] recipes of the week went onto [listName]. */
    data class WeekAddedToList(val count: Int, val listName: String) : MealPlanEvent

    /** Undo with [MealPlanViewModel.restore]. */
    data class Removed(val entry: MealPlanEntry) : MealPlanEvent

    data class Failed(val error: AromaError) : MealPlanEvent
}

/** One Monday-to-Sunday week at a time, starting with the current one. */
@OptIn(ExperimentalCoroutinesApi::class)
class MealPlanViewModel(
    private val mealPlans: MealPlanRepository,
    private val recipes: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val today get() = LocalDate.now(clock)

    private val mutableState = MutableStateFlow(MealPlanUiState(today = today, weekStart = mondayOf(today)))
    val state: StateFlow<MealPlanUiState> = mutableState.asStateFlow()

    private val mutableSearch = MutableStateFlow(PlanSearchState())
    val search: StateFlow<PlanSearchState> = mutableSearch.asStateFlow()

    private val outbox = Channel<MealPlanEvent>(Channel.BUFFERED)
    val events: Flow<MealPlanEvent> = outbox.receiveAsFlow()

    init {
        viewModelScope.launch {
            mutableState
                .map { it.weekStart }
                .distinctUntilChanged()
                .flatMapLatest { start ->
                    mealPlans.range(start, DayOfWeek.entries.size.toLong()).map { entries -> week(start, entries) }
                }
                // The result for a week turned away from while loading is dropped.
                .collect { week -> mutableState.update { if (it.weekStart == week.weekStart) week else it } }
        }
        observeSearch()
        viewModelScope.launch {
            recipes
                .count()
                .map { it > 0 }
                .distinctUntilChanged()
                .collect { any -> mutableSearch.update { it.copy(hasRecipes = any) } }
        }
    }

    /** Also counts the ingredients of the week's recipes, or leaves [MealPlanUiState.weekItems] null without any. */
    private suspend fun week(start: LocalDate, entries: List<MealPlanEntry>): MealPlanUiState {
        val byDay = entries.groupBy { it.date }
        val days = DayOfWeek.entries.map { start.with(it) }.map { MealPlanDay(it, byDay[it].orEmpty()) }
        val week = MealPlanUiState(today = today, weekStart = start, days = days, isLoading = false)
        val planned = week.weekRecipeIds
        return if (planned.isEmpty()) week else week.copy(weekItems = recipes.ingredientCount(planned))
    }

    fun previousWeek() = showWeek(state.value.weekStart.minusWeeks(1))

    fun nextWeek() = showWeek(state.value.weekStart.plusWeeks(1))

    fun thisWeek() = showWeek(mondayOf(today))

    /** Skips the reload when that week already shows. */
    fun showWeekOf(date: LocalDate) {
        val start = mondayOf(date)
        if (start != state.value.weekStart) showWeek(start)
    }

    private fun showWeek(start: LocalDate) {
        mutableState.value = MealPlanUiState(today = today, weekStart = start)
    }

    fun remove(entry: MealPlanEntry) =
        viewModelScope.launch {
            attempt { mealPlans.delete(entry.id) }
                .onSuccess { outbox.send(MealPlanEvent.Removed(entry)) }
                .onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
        }

    /** A planned recipe sends [MealPlanEvent.Planned] when settings ask to offer its ingredients. */
    fun add(
        date: LocalDate,
        type: MealType,
        recipe: RecipeSummary?,
        title: String,
        note: String,
    ) = viewModelScope.launch {
        attempt { mealPlans.add(date, type, recipe?.id, title, note) }
            .onSuccess {
                if (recipe != null && settings.settings.first().offerShopping) outbox.send(MealPlanEvent.Planned(date, recipe))
            }.onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
    }

    fun move(entry: MealPlanEntry, date: LocalDate, type: MealType) =
        viewModelScope.launch {
            attempt { mealPlans.move(entry.id, date, type) }.onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
        }

    /** Undoes a removal. */
    fun restore(entry: MealPlanEntry) =
        viewModelScope.launch {
            attempt { mealPlans.restore(entry) }.onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
        }

    /** Adds the recipe's ingredients to the shopping list used last. */
    fun shop(entry: MealPlanEntry) =
        viewModelScope.launch {
            val planned = entry.recipe ?: return@launch
            attempt {
                val list = shoppingList()
                val recipe = recipes.get(planned.id) ?: throw AromaError.NotFound()
                shopping.addRecipe(list.id, recipe, 1.0)
                list
            }.onSuccess { outbox.send(MealPlanEvent.AddedToList(it.name)) }
                .onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
        }

    /** Adds the shown week's recipes to the shopping list used last. */
    fun shopWeek() =
        viewModelScope.launch {
            val planned = state.value.weekRecipeIds
            if (planned.isEmpty()) return@launch
            attempt {
                val list = shoppingList()
                val added = planned.mapNotNull { recipes.get(it) }
                added.forEach { shopping.addRecipe(list.id, it, 1.0) }
                list to added.size
            }.onSuccess { (list, count) -> outbox.send(MealPlanEvent.WeekAddedToList(count, list.name)) }
                .onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
        }

    private suspend fun shoppingList(): ShoppingListInfo = shopping.listToFill(settings.settings.first().lastShoppingList)

    /** [text] is null once the sheet closes, which stops the search until the sheet opens again. */
    fun onSearchChange(text: String?) = mutableSearch.update { it.copy(query = text) }

    /**
     * Follows the collection as well as the query, so a recipe added since the plan opened is there to pick. A newer
     * query replaces an older one, so a slow search never delays the current one. A query waits to settle unless it
     * is empty, as when the sheet opens.
     */
    @OptIn(FlowPreview::class)
    private fun observeSearch() =
        viewModelScope.launch {
            mutableSearch
                .map { it.query }
                .distinctUntilChanged()
                .debounce { if (it.isNullOrEmpty()) 0L else SEARCH_SETTLE_MILLIS }
                .onEach { query -> mutableSearch.update { it.copy(isLoading = query != null) } }
                .flatMapLatest { query ->
                    if (query == null) {
                        flowOf(emptyList())
                    } else {
                        recipes.recipes(RecipeQuery(search = query), limit = SEARCH_RESULTS).catch { emit(emptyList()) }
                    }
                }.collect { results -> mutableSearch.update { it.copy(results = results, isLoading = false) } }
        }

    private companion object {
        const val SEARCH_SETTLE_MILLIS = 150L
        const val SEARCH_RESULTS = 20
    }
}

private fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)
