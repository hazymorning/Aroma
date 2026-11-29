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
import app.aroma.data.network.ServerConnection
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate

/** Recipe search inside the "plan a meal" sheet. */
data class PlanSearchState(val query: String = "", val results: List<RecipeSummary> = emptyList(), val isLoading: Boolean = false)

sealed interface MealPlanEvent {
    data class AddedToList(val listName: String) : MealPlanEvent

    /** [recipe] is planned for [date], and its ingredients are to be offered for the shopping list. */
    data class Planned(val date: LocalDate, val recipe: RecipeSummary) : MealPlanEvent

    /** [count] recipes of the week went onto [listName]. */
    data class WeekAddedToList(val count: Int, val listName: String) : MealPlanEvent

    /** [entry] is gone from the server; [MealPlanViewModel.restore] plans it again. */
    data class Removed(val entry: MealPlanEntry) : MealPlanEvent

    data class Failed(val error: AromaError) : MealPlanEvent
}

/** Shows a calendar week, Monday to Sunday, as a paper diary does; it opens on the week under way. */
class MealPlanViewModel(
    private val mealPlans: MealPlanRepository,
    private val recipes: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val connection: ServerConnection,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val today get() = LocalDate.now(clock)

    private val mutableState = MutableStateFlow(MealPlanUiState(today = today, weekStart = mondayOf(today)))
    val state: StateFlow<MealPlanUiState> = mutableState.asStateFlow()

    private val mutableSearch = MutableStateFlow(PlanSearchState())
    val search: StateFlow<PlanSearchState> = mutableSearch.asStateFlow()

    private val outbox = Channel<MealPlanEvent>(Channel.BUFFERED)
    val events: Flow<MealPlanEvent> = outbox.receiveAsFlow()

    private val searchQuery = MutableStateFlow("")
    private var loadJob: Job? = null
    private var itemsJob: Job? = null

    /**
     * Entries removed here. The plan is read again once the server confirms a removal, and the copy
     * kept on the phone, which still has the entry, answers first; without this the meal would come
     * back for a moment and leave a second time.
     */
    private val removed = mutableSetOf<Int>()

    init {
        load(refreshing = false)
        observeSearch()
        viewModelScope.launch {
            // Mealie answers again: load anew. Out of reach: what shows is the phone's copy.
            connection.isReachable.drop(1).collect { reachable ->
                if (reachable) load(refreshing = false) else mutableState.update { it.copy(isOffline = true) }
            }
        }
    }

    fun previousWeek() = showWeek(state.value.weekStart.minusDays(7))

    fun nextWeek() = showWeek(state.value.weekStart.plusDays(7))

    fun thisWeek() = showWeek(mondayOf(today))

    /** The week [date] falls into, unless it shows already. */
    fun showWeekOf(date: LocalDate) {
        val start = mondayOf(date)
        if (start != state.value.weekStart) showWeek(start)
    }

    fun refresh() = load(refreshing = true)

    private fun showWeek(start: LocalDate) {
        mutableState.update {
            it.copy(
                weekStart = start,
                today = today,
                isLoading = true,
                days = emptyList(),
                weekItems = null,
                error = null,
            )
        }
        load(refreshing = false)
    }

    private fun load(refreshing: Boolean) {
        loadJob?.cancel()
        val start = state.value.weekStart
        mutableState.update { it.copy(isRefreshing = refreshing) }
        loadJob =
            viewModelScope.launch {
                mealPlans
                    .range(start, 7)
                    .catch { error ->
                        mutableState.update { it.copy(isLoading = false, isRefreshing = false, error = error.toAromaError()) }
                    }.collect { loadable ->
                        val byDay = loadable.data.filterNot { it.id in removed }.groupBy { it.date }
                        val week = (0L until 7L).map { start.plusDays(it) }.map { MealPlanDay(it, byDay[it].orEmpty()) }
                        mutableState.update {
                            it.copy(
                                days = week,
                                isLoading = false,
                                isRefreshing = loadable.isRefreshing && refreshing,
                                isOffline = loadable.isOffline,
                                error = loadable.error,
                            )
                        }
                        countItems(week)
                    }
            }
    }

    /**
     * How many ingredients the week's recipes need, from each recipe's copy on the phone or from
     * Mealie; shown only once every recipe has answered.
     */
    private fun countItems(week: List<MealPlanDay>) {
        val slugs = week.flatMap { day -> day.entries.mapNotNull { it.recipe?.slug } }.distinct()
        itemsJob?.cancel()
        if (slugs.isEmpty()) {
            mutableState.update { it.copy(weekItems = null) }
            return
        }
        itemsJob =
            viewModelScope.launch {
                val counts =
                    slugs.map { slug ->
                        attempt {
                            recipes
                                .recipe(slug)
                                .first()
                                .data.ingredients.size
                        }.getOrNull()
                    }
                mutableState.update {
                    it.copy(
                        weekItems =
                            counts.takeIf { all -> all.none { count -> count == null } }?.sumOf { count ->
                                count
                                    ?: 0
                            },
                    )
                }
            }
    }

    fun delete(entry: MealPlanEntry) =
        viewModelScope.launch {
            val before = state.value.days
            removed += entry.id
            mutableState.update { state -> state.copy(days = state.days.map { day -> day.copy(entries = day.entries - entry) }) }
            attempt { mealPlans.delete(entry.id) }
                .onSuccess {
                    load(refreshing = false)
                    outbox.send(MealPlanEvent.Removed(entry))
                }.onFailure { error ->
                    removed -= entry.id
                    mutableState.update { it.copy(days = before) }
                    outbox.send(MealPlanEvent.Failed(error.toAromaError()))
                }
        }

    /** Plans a meal; a recipe planned anew, not put back, goes on to offer its ingredients where the settings say so. */
    fun add(
        date: LocalDate,
        type: MealType,
        recipe: RecipeSummary?,
        title: String,
        note: String,
        anew: Boolean = true,
    ) = viewModelScope.launch {
        attempt { mealPlans.add(date, type, recipe?.id, title, note) }
            .onSuccess {
                load(refreshing = false)
                if (anew && recipe != null && settings.settings.first().offerShopping) outbox.send(MealPlanEvent.Planned(date, recipe))
            }.onFailure { outbox.send(MealPlanEvent.Failed(it.toAromaError())) }
    }

    fun move(entry: MealPlanEntry, date: LocalDate, type: MealType) =
        viewModelScope.launch {
            try {
                mealPlans.move(entry.id, date, type)
                load(refreshing = false)
            } catch (error: AromaError) {
                outbox.send(MealPlanEvent.Failed(error))
            }
        }

    /** Undoes a removal; the server gives the entry a new id, everything else stays as it was. */
    fun restore(entry: MealPlanEntry) = add(entry.date, entry.type, entry.recipe, entry.title, entry.note, anew = false)

    /** Puts all ingredients of a planned recipe on the most recently used shopping list. */
    fun shop(entry: MealPlanEntry) =
        viewModelScope.launch {
            val recipe = entry.recipe ?: return@launch
            try {
                val list = shoppingList()
                shopping.addRecipe(list.id, recipe.id, 1.0, ingredients = null)
                outbox.send(MealPlanEvent.AddedToList(list.name))
            } catch (error: AromaError) {
                outbox.send(MealPlanEvent.Failed(error))
            }
        }

    /** Puts the ingredients of every recipe planned in the shown week on the most recently used list. */
    fun shopWeek() =
        viewModelScope.launch {
            val recipes =
                state.value.days
                    .flatMap { day -> day.entries.mapNotNull { it.recipe } }
                    .distinctBy { it.id }
            if (recipes.isEmpty()) return@launch
            try {
                val list = shoppingList()
                recipes.forEach { shopping.addRecipe(list.id, it.id, 1.0, ingredients = null) }
                outbox.send(MealPlanEvent.WeekAddedToList(recipes.size, list.name))
            } catch (error: AromaError) {
                outbox.send(MealPlanEvent.Failed(error))
            }
        }

    private suspend fun shoppingList(): ShoppingListInfo {
        val lists = shopping.lists().first { !it.isRefreshing }.data
        val preferred = settings.settings.first().lastShoppingList
        return lists.firstOrNull { it.id == preferred } ?: lists.firstOrNull() ?: throw AromaError.NotFound()
    }

    fun onSearchChange(text: String) {
        mutableSearch.update { it.copy(query = text) }
        searchQuery.value = text
    }

    /** A newer query cancels the search for an older one, so a slow answer never holds up the current. */
    @OptIn(FlowPreview::class)
    private fun observeSearch() =
        viewModelScope.launch {
            searchQuery.debounce(250).collectLatest { text ->
                mutableSearch.update { it.copy(isLoading = true) }
                val results =
                    attempt { recipes.page(RecipeQuery(search = text), page = 1, perPage = 20).items }
                        .getOrDefault(emptyList())
                mutableSearch.update { it.copy(results = results, isLoading = false) }
            }
        }
}

/** The Monday of the week [date] falls into. */
private fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)
