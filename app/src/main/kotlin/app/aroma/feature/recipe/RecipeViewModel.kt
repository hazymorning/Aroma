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

    /** [recipe] was unsaved; the snackbar offers to save it again. */
    data class Unsaved(val recipe: Recipe) : RecipeEvent

    data class Failed(val error: AromaError) : RecipeEvent

    /** The rating was cleared; [stars] allows restoring it. */
    data class Unrated(val stars: Int) : RecipeEvent

    /** [before] allows undo, when still known. */
    data class Reworked(val before: Recipe?) : RecipeEvent

    data class ReworkFailed(val error: AromaError) : RecipeEvent
}

/**
 * Observes the stored recipe, so changes from anywhere show up.
 * A long press can switch the recipe in place ([show]), so the shown id is kept in saved state.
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

    /** Null until the AI settings are first read. */
    private var aiNow: AiSettingsState? = null

    private val mutableState = MutableStateFlow(RecipeUiState())
    val state: StateFlow<RecipeUiState> = mutableState.asStateFlow()

    private val outbox = Channel<RecipeEvent>(Channel.BUFFERED)
    val events: Flow<RecipeEvent> = outbox.receiveAsFlow()

    /** Collected only while the page is visible, which tells the rework whether to notify. */
    val rework: StateFlow<ReworkJob?> =
        shown
            .flatMapLatest(reworks::job)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** Null while loading. */
    val shoppingLists: StateFlow<List<ShoppingListInfo>?> = shopping.lists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** The list used last, offered first. */
    val preferredListId: StateFlow<String?> =
        settings.settings.map { it.lastShoppingList }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** Whether planning goes on to offer the ingredients for shopping. */
    val offersShopping: StateFlow<Boolean> =
        settings.settings.map { it.offerShopping }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Indexes of staples and ingredients marked at hand today; null until recipe and settings load. */
    val atHand: StateFlow<Set<Int>?> =
        combine(mutableState.map { it.recipe }.distinctUntilChanged(), settings.settings) { recipe, app ->
            val have = app.pantryOn(LocalDate.now())
            recipe?.ingredients?.indices?.filterTo(mutableSetOf()) { Pantry.atHand(recipe.ingredients[it], have, app.staples) }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    val organizers: StateFlow<Organizers?> =
        organizerRepository.organizers().stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(),
            null,
        )

    /** Null until loaded. */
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
                    // Switching recipes resets page state except the measure setting.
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
                mutableState.update { it.copy(aiAvailable = now.ready, sendsTo = now.setup.takeIf { !now.disclosed }) }
            }
        }
    }

    /** [translate] targets the app language and is remembered; the sheet has already disclosed the AI. */
    fun rework(translate: Boolean) {
        val recipe = state.value.recipe ?: return
        reworks.start(ReworkRequest(recipe.id, recipe.name, translateTo = Locale.getDefault().toLanguageTag().takeIf { translate }))
        viewModelScope.launch {
            aiNow?.setup?.let { ai.disclose(it) }
            settings.setTranslateImports(translate)
        }
    }

    fun onReworkShown(outcome: ReworkOutcome) {
        reworks.shown(shown.value)
        when (outcome) {
            is ReworkOutcome.Reworked -> outbox.trySend(RecipeEvent.Reworked(outcome.before))
            is ReworkOutcome.Failed -> outbox.trySend(RecipeEvent.ReworkFailed(outcome.error))
        }
    }

    /** Restores the pre-rework recipe in a single change. */
    fun undoRework(before: Recipe) =
        viewModelScope.launch {
            attempt { reworks.undo(before) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
        }

    /** Switches the page to [recipeId], as the long-press menu does for each pressed recipe. */
    fun show(recipeId: String) {
        saved[RECIPE] = recipeId
    }

    fun setScale(scale: Double) = mutableState.update { it.copy(scale = scale) }

    /** Changes the global measure setting, not just this page. */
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

    /** Undoes an unsave; takes [recipe] because the page may show another recipe by now. */
    fun resave(recipe: Recipe) {
        viewModelScope.launch {
            attempt { recipes.setFavorite(recipe.id, true) }.onFailure { outbox.send(RecipeEvent.Failed(it.toAromaError())) }
        }
    }

    /** [stars] of 0 clears the rating and offers an undo. */
    fun rate(stars: Int) {
        val before = state.value.userRating
        act { recipe ->
            recipes.rate(recipe.id, stars)
            if (stars == 0) before?.let { outbox.send(RecipeEvent.Unrated(it.toInt())) }
        }
    }

    /** Adds ingredients by recipe index at the page's scale; a null [list] means a new list. */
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

    /** Toggles membership by refiling the recipe; read-only cookbooks are ignored. */
    fun toggleCookbook(choice: CookbookChoice) {
        choice.change?.let(::file)
    }

    /** Creates a cookbook backed by a tag of the same name, then files the recipe there. */
    fun addToNewCookbook(name: String) =
        act { recipe ->
            val book = cookbookRepository.get(cookbookRepository.create(name, "", FilingChoice())) ?: return@act
            val known = organizerRepository.organizers().first()
            CookbookChoice.of(book, Filing(recipe.categories, recipe.tags), known, held = false).change?.let(::file)
        }

    /** Updates the page at once; saves run in order, each after the previous finishes. */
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
