package app.aroma.feature.pantry

import androidx.lifecycle.SavedStateHandle
import app.aroma.core.format.Pantry
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryWord
import app.aroma.core.model.Staple
import app.aroma.core.model.enumOrNull
import app.aroma.data.repository.PantryIndex
import app.aroma.data.repository.PantryRepository
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class PantryCleared(val before: List<String>)

class PantryViewModel(
    private val pantry: PantryRepository,
    private val settings: SettingsRepository,
    private val saved: SavedStateHandle,
) : AromaViewModel<PantryCleared>() {
    /** What is at hand is forgotten the day after, but not while the cook looks at this page. */
    @Volatile
    private var opened = LocalDate.now()
    private val query = MutableStateFlow("")
    private val meal = saved.getStateFlow<String?>(MEAL, null).map { enumOrNull<Meal>(it) }
    private val have =
        settings.settings
            .onStart { opened = LocalDate.now() }
            .map { it.pantrySince(opened) }
            .distinctUntilChanged()
    private val staples = settings.settings.map { it.staples }.distinctUntilChanged()
    private val index = pantry.index.onEach { if (!it.isComplete) change { pantry.fill() } }
    private val foods: StateFlow<Foods?> = combine(index, staples, ::foodsIn).flowOn(Dispatchers.Default).whileShown(null)

    val state: StateFlow<PantryUiState> =
        combine(foods, have, meal, ::Choice)
            .conflate()
            .map { it to pageOf(it) }
            .combine(query) { (choice, page), text -> page.typing(text, choice) }
            .flowOn(Dispatchers.Default)
            .whileShown(PantryUiState())

    private fun foodsIn(index: PantryIndex, staples: Set<Staple>) = Foods(index, staples, before = foods.value)

    private fun pageOf(choice: Choice): PantryUiState {
        val foods = choice.foods ?: return PantryUiState()
        val (recipes, read, total) = foods.index
        val offered = foods.offered.orEmpty()
        // The user's other foods lead, so the offered ones keep their places.
        val others = choice.have.filter { food -> offered.none { Pantry.sameFood(it, food) } }
        return PantryUiState(
            have = choice.have,
            words =
                others.map { OfferedFood(it, chosen = true) } +
                    offered.map { name -> OfferedFood(name, chosen = choice.have.any { Pantry.sameFood(it, name) }) },
            isGathering = foods.offered == null,
            meals = Meal.CHOICES.filter { meal -> recipes.any { meal.suits(it.summary) } },
            meal = choice.meal,
            matches =
                Pantry.matches(
                    if (choice.meal == null) recipes else recipes.filter { choice.meal.suits(it.summary) },
                    choice.have,
                    foods.staples,
                ),
            staples = foods.staples,
            read = read,
            total = total,
            isLoaded = true,
        )
    }

    private fun PantryUiState.typing(text: String, choice: Choice): PantryUiState {
        if (choice.foods == null || text.isBlank()) return copy(query = text)
        val words = Pantry.suggestions(choice.foods.vocabulary, text, choice.have, SUGGESTED).map { OfferedFood(it.name, chosen = false) }
        return copy(query = text, words = words, isGathering = false)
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
            val known = foods.value?.vocabulary.orEmpty()
            val named = Pantry.parse(typed, known)
            val unknown = named.singleOrNull()?.takeIf { name -> known.none { it.name == name } }
            val suggested = unknown?.let { Pantry.suggestions(known, typed, have, 1).firstOrNull() }
            have.adding(if (suggested == null) named else listOf(suggested.name))
        }
    }

    /** A food picked while typing completes the entry. */
    fun toggle(name: String) {
        query.value = ""
        keep { have -> if (have.any { Pantry.sameFood(it, name) }) have.filterNot { Pantry.sameFood(it, name) } else have + name }
    }

    fun clearFoods() {
        val before = state.value.have
        if (before.isEmpty()) return
        keep { emptyList() }
        send(PantryCleared(before))
    }

    fun restore(before: List<String>) = keep { it.adding(before) }

    private fun keep(foods: (List<String>) -> List<String>) =
        change { withContext(Dispatchers.Default) { settings.changePantry(opened, foods) } }

    private fun List<String>.adding(foods: List<String>): List<String> = this + foods.filter { food -> none { Pantry.sameFood(it, food) } }

    fun chooseMeal(meal: Meal?) {
        saved[MEAL] = meal?.name
    }

    fun toggleStaple(staple: Staple) =
        change { settings.change { it.copy(staples = if (staple in it.staples) it.staples - staple else it.staples + staple) } }

    fun resetStaples() = change { settings.change { it.copy(staples = Staple.DEFAULT) } }

    private class Choice(val foods: Foods?, val have: List<String>, val meal: Meal?)

    private companion object {
        const val MEAL = "meal"
        const val SUGGESTED = 8
    }
}

/** The foods of the recipes read so far, without the [staples]. */
private class Foods(val index: PantryIndex, val staples: Set<Staple>, before: Foods?) {
    val vocabulary: List<PantryWord> by lazy { Pantry.vocabulary(index.recipes, staples) }

    /** The foods used most, known once every recipe is read. They keep their places until the staples change. */
    val offered: List<String>? =
        before?.offered?.takeIf { it.isNotEmpty() && before.staples == staples }
            ?: if (index.isComplete) vocabulary.take(OFFERED).map { it.name } else null

    private companion object {
        const val OFFERED = 12
    }
}
