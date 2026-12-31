package app.aroma.feature.mealplan

import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.AromaError
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.DayOfWeek
import java.time.LocalDate

data class PlanSearchState(val query: String = "", val results: List<RecipeSummary>? = null)

sealed interface MealPlanEvent {
    data class OfferIngredients(val date: LocalDate, val recipe: RecipeSummary) : MealPlanEvent

    data class RecipeAddedToList(val listName: String) : MealPlanEvent

    data class WeekAddedToList(val recipes: Int, val listName: String) : MealPlanEvent

    data class Removed(val entry: MealPlanEntry) : MealPlanEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class MealPlanViewModel(
    private val mealPlans: MealPlanRepository,
    private val recipes: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
) : AromaViewModel<MealPlanEvent>() {
    private val today = days()

    /** The Monday of the week the cook turned to. Null is this week, which moves on with the calendar. */
    private val otherWeek = MutableStateFlow<LocalDate?>(null)

    val state: StateFlow<MealPlanUiState> =
        combine(today, otherWeek) { today, other -> MealPlanUiState(today, weekStart = other ?: mondayOf(today)) }
            .flatMapLatest(::loaded)
            .whileShown(LocalDate.now().let { MealPlanUiState(it, weekStart = mondayOf(it)) })

    val hasRecipes: StateFlow<Boolean> = recipes.count().map { it > 0 }.whileShown(true)

    private val query = MutableStateFlow("")
    val search: StateFlow<PlanSearchState> =
        combine(query, recipes.search(query, RecipeQuery()), ::PlanSearchState).whileShown(PlanSearchState())

    private fun loaded(week: MealPlanUiState): Flow<MealPlanUiState> =
        mealPlans
            .range(week.weekStart, DAYS_PER_WEEK)
            .flatMapLatest { entries ->
                val meals = entries.groupBy { it.date }
                val days = DayOfWeek.entries.map { week.weekStart.with(it) }.map { MealPlanDay(it, meals[it].orEmpty()) }
                val planned = week.copy(days = days)
                combine(recipes.ingredientCounts(planned.recipesAhead), shopping.recipesOnLists(week.weekStart)) { counts, onLists ->
                    planned.copy(toBuy = counts, onLists = onLists)
                }
            }.onStart { if (state.value.weekStart != week.weekStart) emit(week) }

    fun previousWeek() = turnWeek(-1)

    fun nextWeek() = turnWeek(1)

    private fun turnWeek(weeks: Long) = showWeekOf((otherWeek.value ?: LocalDate.now()).plusWeeks(weeks))

    fun thisWeek() = showWeekOf(LocalDate.now())

    fun showWeekOf(date: LocalDate) {
        otherWeek.value = mondayOf(date).takeIf { it != mondayOf(LocalDate.now()) }
    }

    fun remove(entry: MealPlanEntry) =
        change {
            mealPlans.delete(entry.id)
            send(MealPlanEvent.Removed(entry))
        }

    fun restore(entry: MealPlanEntry) = change { mealPlans.restore(entry) }

    fun move(entry: MealPlanEntry, date: LocalDate, meal: Meal) = change { mealPlans.move(entry.id, date, meal) }

    fun add(
        date: LocalDate,
        meal: Meal,
        recipe: RecipeSummary?,
        title: String,
        note: String,
    ) = change {
        mealPlans.add(date, meal, recipe?.id, title, note)
        if (recipe != null && settings.offersToBuy(recipes.get(recipe.id))) {
            send(MealPlanEvent.OfferIngredients(date, recipe))
        }
    }

    fun shop(entry: MealPlanEntry) =
        change {
            val planned = entry.recipe ?: return@change
            val list = lastUsedList()
            shopping.addRecipe(list.id, recipes.get(planned.id) ?: throw AromaError.NotFound(), 1.0)
            send(MealPlanEvent.RecipeAddedToList(list.name))
        }

    fun shopWeek() =
        change {
            val missing = state.value.missing
            if (missing.isEmpty()) return@change
            val list = lastUsedList()
            val added = missing.mapNotNull { recipes.get(it) }
            shopping.addRecipes(list.id, added)
            send(MealPlanEvent.WeekAddedToList(added.size, list.name))
        }

    private suspend fun lastUsedList(): ShoppingListInfo = shopping.listToFill(settings.settings.first().lastShoppingList)

    fun onSearchChange(text: String) {
        query.value = text
    }

    private companion object {
        const val DAYS_PER_WEEK = 7L
    }
}

private fun mondayOf(date: LocalDate): LocalDate = date.with(DayOfWeek.MONDAY)
