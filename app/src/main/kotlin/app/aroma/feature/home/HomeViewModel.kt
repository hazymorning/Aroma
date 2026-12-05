package app.aroma.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Meal
import app.aroma.core.model.Photo
import app.aroma.core.model.RecipeSummary
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.reminder.RatingReminder
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** What became of planning a suggestion for today. */
sealed interface HomeEvent {
    /** [recipe] is planned for [date]; where [offerShopping], its ingredients are offered for the shopping list. */
    data class Planned(val date: LocalDate, val recipe: RecipeSummary, val offerShopping: Boolean) : HomeEvent

    data class Failed(val error: AromaError) : HomeEvent
}

/** Home, from the phone's own data: each section follows its data as it changes. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    private val mealPlans: MealPlanRepository,
    shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val reminder: RatingReminder,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeUiState(greeting = greetingFor(LocalTime.now(clock)), date = LocalDate.now(clock)))
    val state: StateFlow<HomeUiState> = mutableState.asStateFlow()

    private val outbox = Channel<HomeEvent>(Channel.BUFFERED)
    val events: Flow<HomeEvent> = outbox.receiveAsFlow()

    /** The recipe being rated from the card, which the card itself puts away once that is kept. */
    private var ratingInFlight: String? = null

    init {
        val today = LocalDate.now(clock)
        val meal = Meal.at(LocalTime.now(clock))
        val ideas =
            organizers
                .organizers()
                .map { meal.namesIn(it) }
                .distinctUntilChanged()
                .flatMapLatest { names -> recipes.suggestions(names, today).map { names.isNotEmpty() to it } }
        collect(combine(mealPlans.range(today.with(DayOfWeek.MONDAY), DAYS_OF_WEEK), recipes.count(), ::Pair)) { (week, count) ->
            copy(week = week, hasRecipes = count > 0, isLoading = false)
        }
        collect(ideas) { (forMeal, list) -> copy(meal = meal, suggestionsForMeal = forMeal, suggestions = list) }
        collect(recipes.quick(today)) { copy(quick = it) }
        collect(recipes.recent()) { copy(recent = it) }
        val openItems =
            combine(shopping.lists(), settings.settings.map { it.lastShoppingList }.distinctUntilChanged()) { lists, preferred ->
                (lists.firstOrNull { it.id == preferred } ?: lists.firstOrNull())?.id
            }.distinctUntilChanged().flatMapLatest { id -> id?.let(shopping::openCount) ?: flowOf(0) }
        collect(openItems) { copy(openItems = it) }
        collect(settings.settings.map { it.name }.distinctUntilChanged()) { copy(name = it) }
        collect(settings.settings.map { it.homeSections }.distinctUntilChanged()) { copy(sections = it) }
        collect(settings.settings.map { it.pantryOn(LocalDate.now(clock)) }.distinctUntilChanged()) { copy(pantry = it) }
        watchReminder()
    }

    private fun <T> collect(source: Flow<T>, apply: HomeUiState.(T) -> HomeUiState) {
        viewModelScope.launch { source.collect { value -> mutableState.update { it.apply(value) } } }
    }

    /** Asks for a rating of the last recipe cooked, until it has one from anywhere. */
    private fun watchReminder() {
        val due =
            reminder.pending.flatMapLatest { cooked ->
                cooked?.let { recipes.recipe(it.recipeId).map { recipe -> cooked to recipe } }
                    ?: flowOf(null)
            }
        viewModelScope.launch {
            due.collect { pair ->
                val (cooked, recipe) = pair ?: (null to null)
                // Rated elsewhere meanwhile, or gone; a rating from this card clears it itself once kept.
                if (cooked != null && cooked.recipeId != ratingInFlight && (recipe == null || recipe.rating != null)) {
                    reminder.clear(cooked.recipeId)
                    return@collect
                }
                mutableState.update { state ->
                    state.copy(
                        toRate =
                            cooked?.let {
                                RateReminder(
                                    recipeId = it.recipeId,
                                    name = recipe?.name ?: it.name,
                                    photo = recipe?.photo ?: it.photoId?.let(::Photo),
                                    stars = state.toRate?.takeIf { shown -> shown.recipeId == it.recipeId }?.stars,
                                )
                            },
                    )
                }
            }
        }
    }

    fun rateCooked(stars: Int) {
        val toRate = state.value.toRate ?: return
        mutableState.update { it.copy(toRate = toRate.copy(stars = stars)) }
        ratingInFlight = toRate.recipeId
        viewModelScope.launch {
            attempt { recipes.rate(toRate.recipeId, stars) }.onFailure {
                ratingInFlight = null
                mutableState.update { it.copy(toRate = toRate) }
                return@launch
            }
            // Long enough to see the stars fill before the card goes.
            delay(THANKS_MILLIS)
            reminder.clear(toRate.recipeId)
            ratingInFlight = null
        }
    }

    fun dismissReminder() {
        val toRate = state.value.toRate ?: return
        viewModelScope.launch { reminder.clear(toRate.recipeId) }
    }

    /** Plans [recipe] for today, as the meal of the hour. */
    fun planToday(recipe: RecipeSummary) {
        val today = LocalDate.now(clock)
        viewModelScope.launch {
            attempt { mealPlans.add(today, state.value.meal.mealType, recipe.id) }
                .onSuccess { outbox.send(HomeEvent.Planned(today, recipe, settings.settings.first().offerShopping)) }
                .onFailure { outbox.send(HomeEvent.Failed(it.toAromaError())) }
        }
    }

    companion object {
        private const val THANKS_MILLIS = 700L
        private const val DAYS_OF_WEEK = 7L

        fun greetingFor(time: LocalTime): Greeting =
            when (time.hour) {
                in 5..10 -> Greeting.Morning
                in 11..13 -> Greeting.Midday
                in 14..16 -> Greeting.Afternoon
                in 17..21 -> Greeting.Evening
                else -> Greeting.Night
            }
    }
}
