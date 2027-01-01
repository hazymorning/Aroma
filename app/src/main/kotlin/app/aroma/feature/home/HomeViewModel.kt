package app.aroma.feature.home

import app.aroma.core.model.Meal
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.pick
import app.aroma.core.model.shoppingAisles
import app.aroma.data.attempt
import app.aroma.data.cooking.CurrentCooking
import app.aroma.data.reminder.RatingReminder
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

sealed interface HomeEvent {
    data object Planned : HomeEvent

    data class OfferIngredients(val date: LocalDate, val recipe: RecipeSummary) : HomeEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val recipes: RecipeRepository,
    private val organizers: OrganizerRepository,
    private val cookbooks: CookbookRepository,
    private val mealPlans: MealPlanRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val reminder: RatingReminder,
    cooking: CurrentCooking,
    known: AppSettings?,
) : AromaViewModel<HomeEvent>() {
    /** The greeting and the meal go by the hour, the plan and the daily picks by the day, also while Home stays open. */
    private val now = everyMinute(::thisHour).whileShown(thisHour())
    private val mutableState =
        MutableStateFlow(
            HomeUiState(Greeting.at(now.value.hour), now.value.toLocalDate()).let { if (known != null) it.setBy(known, it.date) else it },
        )

    /** Items ticked off on Home stay in view, struck through, until Home is left. */
    private val ticked = MutableStateFlow(emptySet<String>())
    private var planning: Job? = null

    private val app = settings.settings.whileShown(null).filterNotNull()
    private val blocks = app.map { it.home }.distinctUntilChanged()

    val state: StateFlow<HomeUiState> =
        mutableState.fedBy(
            combine(app, now) { app, now -> mutableState.update { it.setBy(app, now.toLocalDate()) } },
            now.flatMapLatest(::day),
            cookbooks.covers().onlyFor(HomeKind.Cookbooks, otherwise = emptyList()).into { copy(covers = it) },
            shopping.openCounts().onlyFor(HomeKind.Shopping, otherwise = emptyMap()).into { copy(openItems = it) },
            items().into { copy(items = it) },
            toRate().into { copy(toRate = it) },
            cooking.current.into { copy(cooking = it?.recipeId) },
        )

    private fun HomeUiState.setBy(app: AppSettings, today: LocalDate): HomeUiState =
        copy(name = app.name, blocks = app.home, currentList = app.lastShoppingList, pantry = app.pantrySince(today))

    private fun <T> Flow<T>.into(change: HomeUiState.(T) -> HomeUiState): Flow<T> =
        onEach { value -> mutableState.update { it.change(value) } }

    private fun <T> Flow<T>.onlyFor(vararg kinds: HomeKind, otherwise: T): Flow<T> =
        blocks
            .map { blocks -> blocks.any { it.kind in kinds } }
            .distinctUntilChanged()
            .flatMapLatest { shown -> if (shown) this else flowOf(otherwise) }

    private fun thisHour(): LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.HOURS)

    private fun day(now: LocalDateTime): Flow<Unit> {
        val today = now.toLocalDate()
        val meal = Meal.at(now.toLocalTime())
        return combine(
            mealPlans.range(today.with(DayOfWeek.MONDAY), PLAN_DAYS),
            recipes.count(),
            feeds(today),
            suggestions(today, meal),
            combine(cookbooks.cookbooks(), organizers.organizers(), shopping.lists(), ::HomeSources),
        ) { week, count, feeds, (forMeal, suggestions), sources ->
            mutableState.update {
                it.copy(
                    greeting = Greeting.at(now.hour),
                    date = today,
                    week = week,
                    meal = meal,
                    suggestions = suggestions,
                    suggestionsForMeal = forMeal,
                    feeds = feeds,
                    sources = sources,
                    recipeCount = count,
                    isLoading = false,
                )
            }
        }
    }

    private fun feeds(today: LocalDate): Flow<Map<String, List<RecipeSummary>>> =
        blocks
            .map { blocks -> blocks.mapNotNull { block -> block.recipeQuery(today)?.let { block.id to it } }.toMap() }
            .distinctUntilChanged()
            .flatMapLatest { queries -> together(queries.mapValues { (_, query) -> recipes.recipes(query, FEED_SIZE) }) }

    private fun suggestions(today: LocalDate, meal: Meal): Flow<Pair<Boolean, List<RecipeSummary>>> =
        organizers
            .organizers()
            .map { meal.namesIn(it) }
            .distinctUntilChanged()
            .flatMapLatest { names ->
                val query = RecipeQuery(mealNames = names, sort = RecipeSort.Random, seed = today.toString())
                recipes.recipes(query, FEED_SIZE).map { names.isNotEmpty() to it }
            }.onlyFor(HomeKind.Today, HomeKind.Ideas, otherwise = false to emptyList())

    private fun items(): Flow<Map<String, List<ShoppingItem>>> =
        combine(app, shopping.lists()) { app, lists ->
            app.home.filter { it.kind == HomeKind.Shopping }.mapNotNull { lists.pick(it.source, app.lastShoppingList)?.id }
        }.distinctUntilChanged()
            .flatMapLatest { ids -> together(ids.associateWith(shopping::list)) }
            .combine(ticked) { lists, ticked ->
                lists.mapValues { (_, list) -> list?.shoppingAisles(ticked).orEmpty().flatMap { it.items } }
            }

    fun toggleItem(listId: String, item: ShoppingItem) {
        ticked.update { it + item.id }
        change { shopping.toggle(listId, item.id) }
    }

    fun forgetTicked() = ticked.update { emptySet() }

    fun showAnotherRandom(id: String) = mutableState.update { it.copy(rolls = it.rolls + (id to (it.rolls[id] ?: 0) + 1)) }

    /** The recipe cooked last, until it is rated anywhere or deleted. */
    private fun toRate(): Flow<RateReminder?> =
        reminder.pending.flatMapLatest { id ->
            if (id == null) flowOf(null) else recipes.recipe(id).mapLatest { reminderOf(id, it) }
        }

    private suspend fun reminderOf(id: String, recipe: Recipe?): RateReminder? {
        if (recipe != null && recipe.rating == null) return RateReminder(id, recipe.name, recipe.photo)
        // The stars stay a moment before the box goes, so the rating is seen.
        if (mutableState.value.toRate?.stars != null) delay(STARS_SEEN_MILLIS)
        attempt { reminder.clear(id) }
        return null
    }

    fun rateCooked(stars: Int) {
        val toRate = mutableState.value.toRate ?: return
        mutableState.update { it.copy(toRate = toRate.copy(stars = stars)) }
        change {
            attempt { recipes.rate(toRate.recipeId, stars) }
                .onFailure { mutableState.update { it.copy(toRate = toRate) } }
                .getOrThrow()
        }
    }

    fun dismissReminder() {
        val toRate = mutableState.value.toRate ?: return
        change { reminder.clear(toRate.recipeId) }
    }

    /** A second tap does nothing, also while the suggestions fade out. */
    fun planToday(recipe: RecipeSummary) {
        val home = mutableState.value
        if (planning?.isActive == true || home.todays.isNotEmpty()) return
        planning =
            change {
                mealPlans.add(home.date, home.meal, recipe.id)
                val offers = settings.offersToBuy(recipes.get(recipe.id))
                send(if (offers) HomeEvent.OfferIngredients(home.date, recipe) else HomeEvent.Planned)
            }
    }

    private companion object {
        const val STARS_SEEN_MILLIS = 700L
        const val PLAN_DAYS = 14L
    }
}

private fun <T> together(flows: Map<String, Flow<T>>): Flow<Map<String, T>> =
    if (flows.isEmpty()) flowOf(emptyMap()) else combine(flows.map { (id, flow) -> flow.map { id to it } }) { it.toMap() }
