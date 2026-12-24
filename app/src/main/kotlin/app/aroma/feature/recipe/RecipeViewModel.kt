package app.aroma.feature.recipe

import androidx.lifecycle.viewModelScope
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.Pantry
import app.aroma.core.format.StepReader
import app.aroma.core.model.CookbookChoice
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizers
import app.aroma.core.model.Recipe
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSettings
import app.aroma.data.importer.Rework
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.settings.has
import app.aroma.feature.editor.RecipeReworks
import app.aroma.feature.editor.ReworkJob
import app.aroma.feature.editor.ReworkOutcome
import app.aroma.feature.editor.ReworkRequest
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.Locale

sealed interface RecipeEvent {
    data class AddedToList(val listName: String) : RecipeEvent

    /** The ingredients are offered if the settings say so and there is something to buy. */
    data class Planned(val day: LocalDate, val offersIngredients: Boolean) : RecipeEvent

    data object Deleted : RecipeEvent

    data class Unsaved(val recipeId: String) : RecipeEvent

    data class Unrated(val stars: Int) : RecipeEvent

    data class Reworked(val outcome: ReworkOutcome) : RecipeEvent
}

data class ShoppingLists(val all: List<ShoppingListInfo>, val lastUsed: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class RecipeViewModel(
    recipeId: String,
    locale: Locale,
    private val recipes: RecipeRepository,
    private val organizerRepository: OrganizerRepository,
    private val cookbookRepository: CookbookRepository,
    private val shopping: ShoppingRepository,
    private val mealPlans: MealPlanRepository,
    private val settings: SettingsRepository,
    private val reworks: RecipeReworks,
    private val ai: AiSettings,
) : AromaViewModel<RecipeEvent>() {
    private val language = MutableStateFlow(locale)
    private val mutableState = MutableStateFlow(RecipeUiState(recipeId))
    private val shown = mutableState.map { it.id }.distinctUntilChanged()
    private val stepReader = StepReader()

    val state: StateFlow<RecipeUiState> =
        mutableState.fedBy(
            page(),
            combine(shown, ai.state) { _, now ->
                mutableState.update { it.copy(aiAvailable = now.ready, sendsTo = now.setup.takeIf { !now.disclosed }) }
            },
        )

    /** A rework that ends while nobody watches it sends a notification, so the page stops watching as soon as it is left. */
    val rework: StateFlow<ReworkJob?> = shown.flatMapLatest(reworks::job).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    val shoppingLists: StateFlow<ShoppingLists?> =
        combine(shopping.lists(), settings.settings) { lists, app -> ShoppingLists(lists, app.lastShoppingList) }.whileShown(null)

    val organizers: StateFlow<Organizers?> = organizerRepository.organizers().whileShown(null)

    val cookbooksByRecipe: StateFlow<Map<String, List<CookbookChoice>>> =
        shown
            .flatMapLatest { id ->
                combine(
                    cookbookRepository.cookbooks(),
                    mutableState.mapNotNull { state -> state.recipe.takeIf { state.id == id } }.distinctUntilChanged(),
                    organizerRepository.organizers(),
                    cookbookRepository.holding(id),
                    settings.settings.map { it.home }.distinctUntilChanged(),
                ) { books, recipe, organizers, holding, home ->
                    val choices =
                        books.map { book ->
                            val onHome = home.has(HomeKind.Cookbook, book.id)
                            CookbookChoice.of(book, recipe.organizers, organizers, listed = book.id in holding, onHome = onHome)
                        }
                    mapOf(id to choices)
                }
            }.whileShown(emptyMap())

    private val filing = Mutex()
    private val running = mutableMapOf<QuickAction, Job?>()
    private var confirming: Job? = null

    private fun page(): Flow<Unit> =
        combine(
            shown.flatMapLatest { id -> recipes.recipe(id).map { id to it } },
            settings.settings,
            mutableState.map { it.scale }.distinctUntilChanged(),
            language,
            days(),
        ) { (id, recipe), app, scale, language, today ->
            val amountsAt = scale.takeIf { app.amountsInSteps }
            val steps = recipe?.let { stepReader.read(it, app.measureSystem, language, amountsAt) }.orEmpty()
            val pantry = app.pantrySince(today)
            val ingredients = recipe?.ingredients.orEmpty()
            val atHand = ingredients.indices.filter { Pantry.atHand(ingredients[it], pantry, app.staples) }.toSet()
            mutableState.update { state ->
                if (state.id != id) return@update state
                state.copy(
                    recipe = recipe,
                    steps = steps,
                    atHand = atHand,
                    today = today,
                    measures = app.measureSystem,
                    ingredientsInSteps = app.ingredientsInSteps,
                    translate = app.translateImports,
                    error = if (recipe == null) AromaError.NotFound() else null,
                )
            }
        }.flowOn(Dispatchers.Default)

    fun show(recipeId: String, locale: Locale) {
        language.value = locale
        if (mutableState.value.id == recipeId) return
        mutableState.value = RecipeUiState(recipeId)
        running.clear()
    }

    fun rework(translate: Boolean) =
        changeRecipe { recipe ->
            reworks.start(ReworkRequest(recipe.id, recipe.name, language.value.toLanguageTag().takeIf { translate }))
            mutableState.value.sendsTo?.let { ai.disclose(it) }
            settings.change { it.copy(translateImports = translate) }
        }

    fun onReworkShown(outcome: ReworkOutcome) {
        reworks.shown(mutableState.value.id)
        send(RecipeEvent.Reworked(outcome))
    }

    fun undoRework(rework: Rework) = change { reworks.undo(rework) }

    fun setScale(scale: Double) = mutableState.update { it.copy(scale = scale) }

    fun setMeasures(system: MeasureSystem) = change { settings.change { it.copy(measureSystem = system) } }

    fun toggleIngredient(index: Int) =
        mutableState.update {
            val checked = it.checkedIngredients
            it.copy(checkedIngredients = if (index in checked) checked - index else checked + index)
        }

    fun toggleFavorite() =
        changeRecipe { recipe ->
            recipes.setFavorite(recipe.id, !recipe.isFavorite)
            if (recipe.isFavorite) send(RecipeEvent.Unsaved(recipe.id))
        }

    fun saveAgain(recipeId: String) = change { recipes.setFavorite(recipeId, true) }

    fun rate(stars: Int) =
        changeRecipe { recipe ->
            recipes.rate(recipe.id, stars)
            if (stars == 0) recipe.rating?.let { send(RecipeEvent.Unrated(it.toInt())) }
        }

    fun addToList(list: ShoppingListInfo?, ingredients: Set<Int>) =
        once(QuickAction.Shop) { recipe ->
            val target = list ?: shopping.listToFill(null)
            shopping.addRecipe(target.id, recipe, mutableState.value.scale, ingredients)
            settings.change { it.copy(lastShoppingList = target.id) }
            send(RecipeEvent.AddedToList(target.name))
        }

    fun plan(day: LocalDate, meal: Meal) =
        once(QuickAction.Plan) { recipe ->
            mealPlans.add(day, meal, recipe.id)
            send(RecipeEvent.Planned(day, settings.offersToBuy(recipe)))
        }

    fun addToNewCookbook(name: String) =
        changeRecipe { recipe ->
            val book = cookbookRepository.get(cookbookRepository.create(name, "", FilingChoice())) ?: return@changeRecipe
            val known = organizerRepository.organizers().first()
            CookbookChoice.of(book, recipe.organizers, known).change?.let(::file)
        }

    /** The choice shows at once. Choices made in a row are saved one after another, so the last one counts. */
    fun file(organizers: Organizers) =
        changeRecipe { recipe ->
            val filed = recipe.copy(categories = organizers.categories, tags = organizers.tags)
            mutableState.update { it.copy(recipe = filed) }
            filing.withLock { recipes.file(recipe.id, organizers) }
        }

    fun delete() =
        changeRecipe { recipe ->
            recipes.delete(recipe.id)
            send(RecipeEvent.Deleted)
        }

    /** A second tap while the first is still being saved does nothing. */
    private fun once(action: QuickAction, block: suspend (Recipe) -> Unit) {
        if (running[action]?.isActive == true) return
        running[action] =
            changeRecipe { recipe ->
                block(recipe)
                confirming?.cancel()
                confirming = viewModelScope.launch { confirm(action) }
            }
    }

    private suspend fun confirm(action: QuickAction) {
        mutableState.update { it.copy(confirmed = action) }
        delay(CONFIRM_MILLIS)
        mutableState.update { it.copy(confirmed = null) }
    }

    private fun changeRecipe(block: suspend (Recipe) -> Unit): Job? = mutableState.value.recipe?.let { recipe -> change { block(recipe) } }

    private companion object {
        const val CONFIRM_MILLIS = 1500L
    }
}
