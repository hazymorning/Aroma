package app.aroma.feature.pantry

import androidx.compose.foundation.lazy.items
import androidx.lifecycle.SavedStateHandle
import app.aroma.core.format.Pantry
import app.aroma.core.model.Ingredient
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.PantryWord
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.Staple
import app.aroma.core.model.enumOrNull
import app.aroma.core.model.pick
import app.aroma.data.AromaError
import app.aroma.data.repository.PantryIndex
import app.aroma.data.repository.PantryRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.withContext
import java.time.LocalDate

sealed interface PantryEvent {
    data class Cleared(val before: List<String>) : PantryEvent

    data class AddedToList(val listName: String) : PantryEvent
}

@OptIn(ExperimentalCoroutinesApi::class)
class PantryViewModel(
    private val pantry: PantryRepository,
    private val recipes: RecipeRepository,
    private val shopping: ShoppingRepository,
    private val settings: SettingsRepository,
    private val saved: SavedStateHandle,
) : AromaViewModel<PantryEvent>() {
    /** What is at hand is forgotten the day after, but not while the cook looks at this page. */
    @Volatile
    private var opened = LocalDate.now()
    private val query = MutableStateFlow("")
    private val meal = saved.getStateFlow<String?>(MEAL, null).map { enumOrNull<Meal>(it) }
    private val chosen: Flow<Chosen> =
        settings.settings
            .onStart { opened = LocalDate.now() }
            .map { it.pantrySince(opened) }
            .distinctUntilChanged()
            .runningFold(Chosen()) { before, have -> Chosen(have, before.sinceOpened.adding(have)) }
            .drop(1)
    private val staples = settings.settings.map { it.staples }.distinctUntilChanged()
    private val index = pantry.index.onEach { if (!it.isComplete) change { pantry.fill() } }
    private val foods: StateFlow<Foods?> = combine(index, staples, ::foodsIn).flowOn(Dispatchers.Default).whileShown(null)

    /** What is open on the shopping list that would be filled. */
    private val toBuy: Flow<List<ShoppingItem>> =
        combine(shopping.lists(), settings.settings.map { it.lastShoppingList }) { lists, lastUsed -> lists.pick(lastUsed)?.id }
            .distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(null) else shopping.list(id) }
            .map { it.open() }
            .distinctUntilChanged()
    private val buying = mutableMapOf<String, Job>()

    val state: StateFlow<PantryUiState> =
        combine(foods, chosen, meal, ::Choice)
            .conflate()
            .map { it to pageOf(it) }
            .combine(toBuy) { (choice, page), items -> choice to page.copy(onList = page.matches.allOn(items, choice.recipes)) }
            .combine(query) { (choice, page), text -> page.typing(text, choice) }
            .flowOn(Dispatchers.Default)
            .whileShown(PantryUiState())

    private fun foodsIn(index: PantryIndex, staples: Set<Staple>) = Foods(index, staples, before = foods.value)

    private fun pageOf(choice: Choice): PantryUiState {
        val foods = choice.foods ?: return PantryUiState()
        val (recipes, read, total) = foods.index
        val have = choice.chosen.now
        val offered = foods.offered.orEmpty()
        // The cook's other foods lead, so the offered ones keep their places.
        val others = choice.chosen.sinceOpened.filterNot { it.isAmong(offered) }
        val matches = Pantry.matches(recipes, have, foods.staples)
        val meals = Meal.CHOICES.filter { meal -> matches.any { meal.suits(it.recipe) } }
        // With one kind of meal the page offers no choice, so none may hide a recipe there.
        val meal = choice.meal.takeIf { meals.size > 1 && it in meals }
        return PantryUiState(
            have = have,
            foods = (others + offered).map { it.offered(have) },
            isGathering = foods.offered == null,
            meals = meals,
            meal = meal,
            matches = if (meal == null) matches else matches.filter { meal.suits(it.recipe) },
            staples = foods.staples,
            read = read,
            total = total,
            isLoaded = true,
        )
    }

    /** The recipes whose missing foods are all on the list. */
    private fun List<PantryMatch>.allOn(items: List<ShoppingItem>, recipes: List<PantryRecipe>): Set<String> {
        val listed = Pantry.listed(flatMapTo(mutableSetOf()) { it.missing }, items, recipes)
        return filter { it.missing.isNotEmpty() && listed.containsAll(it.missing) }.mapTo(mutableSetOf()) { it.recipe.id }
    }

    /** Several foods typed in a row, as in "Zucchini Feta Reis", are offered together. */
    private fun PantryUiState.typing(text: String, choice: Choice): PantryUiState {
        if (choice.foods == null || text.isBlank()) return copy(query = text)
        val vocabulary = choice.foods.vocabulary
        val found = Pantry.suggestions(vocabulary, text, limit = SUGGESTED).map { it.name }.ifEmpty { knownIn(text, vocabulary) }
        return copy(
            query = text,
            foods = found.map { it.offered(have) },
            isGathering = false,
            isTypedStaple = found.isEmpty() && Pantry.atHand(Ingredient(id = "", note = text), have = emptyList(), staples = staples),
        )
    }

    /** The foods that the [text] names. While its last word is still being typed, those before it. */
    private fun knownIn(text: String, vocabulary: List<PantryWord>): List<String> {
        fun known(words: String) = Pantry.parse(words, vocabulary).filter { name -> vocabulary.any { it.name == name } }
        return known(text).ifEmpty { known(text.trimEnd().substringBeforeLast(' ', "")) }
    }

    fun onQueryChange(text: String) {
        query.value = text
    }

    /** A single word that no recipe uses stands for the first food suggested for it. */
    fun add() {
        val typed = query.value.trim()
        if (typed.isEmpty()) return
        query.value = ""
        keep { have ->
            val known = vocabulary()
            val named = Pantry.parse(typed, known)
            val unknown = named.singleOrNull()?.takeIf { name -> known.none { it.name == name } }
            val suggested = unknown?.let { Pantry.suggestions(known, it, limit = 1).firstOrNull() }
            have.adding(if (suggested == null) named else listOf(suggested.name))
        }
    }

    /** A food picked while typing completes the entry, and what was typed before it comes along. */
    fun toggle(name: String) {
        val typed = query.value
        query.value = ""
        keep { have ->
            val known = vocabulary()
            val named =
                listOf(Pantry.parse(typed, known), knownIn(typed, known)).firstOrNull { name.isAmong(it) }
                    ?: (Pantry.parse(Pantry.beforeLast(typed), known) + name)
            val all = have.adding(named)
            if (name.isAmong(have)) all.filterNot { Pantry.sameFood(it, name) } else all
        }
    }

    private fun vocabulary(): List<PantryWord> = foods.value?.vocabulary.orEmpty()

    fun clearFoods() {
        val before = state.value.have
        if (before.isEmpty()) return
        keep { emptyList() }
        send(PantryEvent.Cleared(before))
    }

    fun restore(before: List<String>) = keep { it.adding(before) }

    private fun keep(foods: (List<String>) -> List<String>) =
        change { withContext(Dispatchers.Default) { settings.changePantry(opened, foods) } }

    /** Puts what the [recipe] needs on the list used last, without what is on it already. */
    fun buy(recipe: RecipeSummary) {
        if (buying[recipe.id]?.isActive == true) return
        buying[recipe.id] =
            change {
                val app = settings.settings.first()
                val whole = recipes.get(recipe.id) ?: throw AromaError.NotFound()
                val list = shopping.listToFill(app.lastShoppingList)
                val open = shopping.list(list.id).first().open()
                val others =
                    foods.value
                        ?.index
                        ?.recipes
                        .orEmpty()
                val lines =
                    withContext(Dispatchers.Default) {
                        val missing = Pantry.missing(whole.ingredients, app.pantrySince(opened), app.staples)
                        val listed = Pantry.listed(missing.values.flatten(), open, others)
                        missing.filterValues { foods -> !listed.containsAll(foods) }.keys
                    }
                if (lines.isEmpty()) return@change
                shopping.addRecipe(list.id, whole, scale = 1.0, chosen = lines)
                settings.change { it.copy(lastShoppingList = list.id) }
                send(PantryEvent.AddedToList(list.name))
            }
    }

    fun chooseMeal(meal: Meal?) {
        saved[MEAL] = meal?.name
    }

    fun toggleStaple(staple: Staple) =
        change { settings.change { it.copy(staples = if (staple in it.staples) it.staples - staple else it.staples + staple) } }

    fun resetStaples() = change { settings.change { it.copy(staples = Staple.DEFAULT) } }

    private class Choice(val foods: Foods?, val chosen: Chosen, val meal: Meal?) {
        val recipes: List<PantryRecipe> get() = foods?.index?.recipes.orEmpty()
    }

    private companion object {
        const val MEAL = "meal"
        const val SUGGESTED = 8
    }
}

/** The foods at hand [now], and all that were [sinceOpened]: a tile stays in its place when its food is taken back. */
private class Chosen(val now: List<String> = emptyList(), val sinceOpened: List<String> = emptyList())

private fun List<String>.adding(foods: List<String>): List<String> = this + foods.filterNot { it.isAmong(this) }

private fun String.isAmong(foods: List<String>): Boolean = foods.any { Pantry.sameFood(it, this) }

private fun String.offered(have: List<String>) = OfferedFood(this, chosen = isAmong(have))

private fun ShoppingList?.open(): List<ShoppingItem> = this?.items.orEmpty().filterNot { it.checked }

/** How many foods are offered, besides the cook's own. */
private const val OFFERED_FOODS = 20

/** The foods of the recipes read so far, without the [staples]. */
private class Foods(val index: PantryIndex, val staples: Set<Staple>, before: Foods?) {
    val vocabulary: List<PantryWord> by lazy { Pantry.vocabulary(index.recipes, staples) }

    /** The foods used most, known once every recipe is read. They keep their places until the staples change. */
    val offered: List<String>? =
        before?.offered?.takeIf { it.isNotEmpty() && before.staples == staples }
            ?: if (index.isComplete) vocabulary.take(OFFERED_FOODS).map { it.name } else null
}
