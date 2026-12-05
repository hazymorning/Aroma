package app.aroma.feature.recipe

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.Pantry
import app.aroma.core.model.Filing
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.MealType
import app.aroma.core.model.Organizers
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.place
import app.aroma.data.attempt
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.toAromaError
import app.aroma.feature.editor.RecipeReworks
import app.aroma.feature.editor.ReworkJob
import app.aroma.feature.editor.ReworkOutcome
import app.aroma.feature.editor.ReworkRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/** One-off feedback shown as a snackbar. */
sealed interface RecipeEvent {
    data class AddedToList(val listName: String) : RecipeEvent

    data class Planned(val date: LocalDate) : RecipeEvent

    data object Deleted : RecipeEvent

    /** [recipe] is no longer saved; the snackbar offers to save it again. */
    data class Unsaved(val recipe: Recipe) : RecipeEvent

    data class Failed(val error: AromaError) : RecipeEvent

    /** The user took back their rating of [stars], which they may put back. */
    data class Unrated(val stars: Int) : RecipeEvent

    /** The AI reworked the recipe; [before] is the recipe as it was, to put back, where it is known. */
    data class Reworked(val before: Recipe?) : RecipeEvent

    data class ReworkFailed(val error: AromaError) : RecipeEvent
}

/**
 * The page of the recipe [recipeId], as it is kept on the phone: it follows every change to the recipe,
 * from here or from anywhere else. The long press of a list shows another recipe in the same page
 * ([show]), so the recipe shown is kept with the page.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecipeViewModel(
    recipeId: String,
    private val recipes: RecipeRepository,
    private val organizerRepository: OrganizerRepository,
    private val cookbookRepository: CookbookRepository,
    private val shopping: ShoppingRepository,
    private val mealPlans: MealPlanRepository,
    private val settings: SettingsRepository,
    private val reworks: RecipeReworks,
    private val ai: AiSettings,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val shown = saved.getStateFlow(RECIPE, recipeId)

    /** The AI as it is set up now; null until it is read. */
    private var aiNow: AiSettingsState? = null

    private val mutableState = MutableStateFlow(RecipeUiState())
    val state: StateFlow<RecipeUiState> = mutableState.asStateFlow()

    private val outbox = Channel<RecipeEvent>(Channel.BUFFERED)
    val events: Flow<RecipeEvent> = outbox.receiveAsFlow()

    /**
     * The recipe's rework while there is one. Collected by the recipe's page only while it is shown,
     * which is how the rework knows whether to tell in a notification how it ended.
     */
    val rework: StateFlow<ReworkJob?> =
        shown
            .flatMapLatest(reworks::job)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The shopping lists; null while they load. */
    val shoppingLists: StateFlow<List<ShoppingListInfo>?> = shopping.lists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The list used last, offered first. */
    val preferredListId: StateFlow<String?> =
        settings.settings.map { it.lastShoppingList }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** Whether planning the recipe goes on to offer its ingredients for the shopping list, as the settings say. */
    val offersShopping: StateFlow<Boolean> =
        settings.settings.map { it.offerShopping }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /**
     * The ingredients, by their place in the recipe, that need not go on a list: the staples and what the
     * user said today they have at hand. Null until the recipe and the settings are known.
     */
    val atHand: StateFlow<Set<Int>?> =
        combine(mutableState.map { it.recipe }.distinctUntilChanged(), settings.settings) { recipe, app ->
            val have = app.pantryOn(LocalDate.now())
            recipe?.ingredients?.indices?.filterTo(mutableSetOf()) { Pantry.atHand(recipe.ingredients[it], have, app.staples) }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The categories and tags to file the recipe under. */
    val organizers: StateFlow<Organizers?> =
        organizerRepository.organizers().stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(),
            null,
        )

    /** Each cookbook, whether it holds the recipe, and the filing that takes it in or out; null until loaded. */
    val cookbooks: StateFlow<List<CookbookChoice>?> =
        combine(
            cookbookRepository.cookbooks(),
            mutableState.map { it.recipe }.distinctUntilChanged(),
            organizers,
            shown.flatMapLatest { cookbookRepository.holding(it) },
        ) { books, recipe, organizers, holding ->
            if (recipe == null) return@combine null
            val filing = Filing(recipe.categories, recipe.tags)
            books.map { book -> CookbookChoice.of(book, filing, organizers, held = book.id in holding) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    private var filingJob: Job? = null

    init {
        viewModelScope.launch {
            shown.flatMapLatest { id -> recipes.recipe(id).map { id to it } }.collect { (id, recipe) ->
                mutableState.update { state ->
                    // Another recipe starts the page afresh, keeping only what the settings say.
                    val page = if (state.recipe != null && state.recipe.id != id) RecipeUiState(measures = state.measures) else state
                    page.copy(
                        recipe = recipe,
                        isFavorite = recipe?.isFavorite ?: false,
                        userRating = recipe?.rating,
                        isLoading = false,
                        error = if (recipe == null) AromaError.NotFound() else null,
                    )
                }
            }
        }
        viewModelScope.launch {
            settings.settings.collect { prefs ->
                mutableState.update {
                    it.copy(
                        measures = prefs.measureSystem,
                        ingredientsInSteps = prefs.ingredientsInSteps,
                        amountsInSteps = prefs.amountsInSteps,
                        translate = prefs.translateImports,
                    )
                }
            }
        }
        viewModelScope.launch {
            ai.state.collect { now ->
                aiNow = now
                mutableState.update { it.copy(aiAvailable = now.ready, sendsTo = now.setup.place().takeIf { !now.disclosed }) }
            }
        }
    }

    /**
     * Has the AI rework the recipe, into the app's language where [translate] is set, which is
     * remembered for next time. The sheet that starts it told where the recipe goes.
     */
    fun rework(translate: Boolean) {
        val recipe = state.value.recipe ?: return
        reworks.start(ReworkRequest(recipe.id, recipe.name, translateTo = Locale.getDefault().toLanguageTag().takeIf { translate }))
        viewModelScope.launch {
            aiNow?.setup?.let { ai.disclose(it) }
            settings.setTranslateImports(translate)
        }
    }

    /** The page shows how the rework ended. */
    fun onReworkShown(outcome: ReworkOutcome) {
        reworks.shown(shown.value)
        when (outcome) {
            is ReworkOutcome.Reworked -> outbox.trySend(RecipeEvent.Reworked(outcome.before))
            is ReworkOutcome.Failed -> outbox.trySend(RecipeEvent.ReworkFailed(outcome.error))
        }
    }

    /** Puts back what the rework replaced, in one change. */
    fun undoRework(before: Recipe) =
        viewModelScope.launch {
            attempt { reworks.undo(before) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
        }

    /** Shows the recipe [recipeId] instead, as the menu of a long press does for each recipe pressed. */
    fun show(recipeId: String) {
        saved[RECIPE] = recipeId
    }

    fun setScale(scale: Double) = mutableState.update { it.copy(scale = scale) }

    /** Shows amounts in [system] here and everywhere else, as the setting of the same name does. */
    fun setMeasures(system: MeasureSystem) {
        viewModelScope.launch { settings.setMeasureSystem(system) }
    }

    fun toggleIngredient(index: Int) =
        mutableState.update {
            val checked = it.checkedIngredients
            it.copy(checkedIngredients = if (index in checked) checked - index else checked + index)
        }

    fun toggleFavorite() {
        val wasSaved = state.value.isFavorite
        act { recipe ->
            recipes.setFavorite(recipe.id, !wasSaved)
            if (wasSaved) outbox.send(RecipeEvent.Unsaved(recipe))
        }
    }

    /** Saves [recipe] again, as the snackbar after letting it go offers; it may no longer be the one shown. */
    fun resave(recipe: Recipe) {
        viewModelScope.launch {
            attempt { recipes.setFavorite(recipe.id, true) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
        }
    }

    /** Rates the recipe [stars] out of five, or with 0 takes the rating back and offers to put it back. */
    fun rate(stars: Int) {
        val before = state.value.userRating
        act { recipe ->
            recipes.rate(recipe.id, stars)
            if (stars == 0) before?.let { outbox.send(RecipeEvent.Unrated(it.toInt())) }
        }
    }

    /**
     * Adds the chosen ingredients, by their place in the recipe, to [list] at the page's scale; with no
     * list yet, to the one made for it.
     */
    fun addToList(list: ShoppingListInfo?, ingredientIndexes: Set<Int>) =
        act { recipe ->
            val target = list ?: shopping.listToFill(null)
            shopping.addRecipe(target.id, recipe, state.value.scale, ingredientIndexes)
            settings.setLastShoppingList(target.id)
            outbox.send(RecipeEvent.AddedToList(target.name))
            confirm(QuickAction.Shop)
        }

    fun plan(date: LocalDate, type: MealType) =
        act { recipe ->
            mealPlans.add(date, type, recipe.id)
            outbox.send(RecipeEvent.Planned(date))
            confirm(QuickAction.Plan)
        }

    /** Puts the recipe into the cookbook of [choice], or takes it out, by filing it as the cookbook asks. */
    fun toggleCookbook(choice: CookbookChoice) {
        choice.change?.let(::file)
    }

    /** Makes a cookbook called [name], of a tag of its own name, and puts the recipe in it. */
    fun addToNewCookbook(name: String) =
        act { recipe ->
            val book = cookbookRepository.get(cookbookRepository.create(name, "", FilingChoice())) ?: return@act
            val known = organizerRepository.organizers().first()
            CookbookChoice.of(book, Filing(recipe.categories, recipe.tags), known, held = false).change?.let(::file)
        }

    /** Files the recipe under [filing]: the page shows it at once, and it is kept a moment later, one change after another. */
    fun file(filing: Filing) {
        val recipe = state.value.recipe ?: return
        mutableState.update { it.copy(recipe = recipe.copy(categories = filing.categories, tags = filing.tags)) }
        val before = filingJob
        filingJob =
            viewModelScope.launch {
                before?.join()
                attempt { recipes.file(recipe.id, filing) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
            }
    }

    /** Shows a check on the action's button for a moment. */
    private suspend fun confirm(action: QuickAction) {
        mutableState.update { it.copy(confirmed = action) }
        delay(CONFIRM_MILLIS)
        mutableState.update { if (it.confirmed == action) it.copy(confirmed = null) else it }
    }

    fun delete() =
        act { recipe ->
            recipes.delete(recipe.id)
            outbox.send(RecipeEvent.Deleted)
        }

    private fun act(block: suspend (Recipe) -> Unit) {
        val recipe = state.value.recipe ?: return
        viewModelScope.launch {
            attempt { block(recipe) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
        }
    }

    private companion object {
        const val CONFIRM_MILLIS = 1500L
        const val RECIPE = "recipeId"
    }
}
