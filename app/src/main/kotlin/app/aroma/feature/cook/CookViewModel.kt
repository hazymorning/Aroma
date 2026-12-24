package app.aroma.feature.cook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.format.StepReader
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.reminder.RatingReminder
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.SettingsRepository
import app.aroma.timer.CookingTimer
import app.aroma.timer.CookingTimers
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

class CookViewModel(
    recipeId: String,
    scale: Double,
    locale: Locale,
    private val recipes: RecipeRepository,
    private val timers: CookingTimers,
    private val settings: SettingsRepository,
    private val reminder: RatingReminder,
    private val saved: SavedStateHandle,
) : AromaViewModel<Nothing>() {
    private val language = MutableStateFlow(locale)
    private val stepReader = StepReader()
    private val ownTimers = timers.timers.map { all -> all.filter { it.recipeId == recipeId } }
    private val mutableState =
        MutableStateFlow(
            CookUiState(
                scale = scale,
                checkedIngredients = saved.get<IntArray>(CHECKED)?.toSet().orEmpty(),
                markedCooked = saved[MARKED] ?: false,
            ),
        )
    private var marking: Job? = null

    val ticking: StateFlow<List<CookTimerUi>> =
        combine(ownTimers, timers.now) { own, now -> own.map { it.toUi(now) } }.whileShown(emptyList())

    val state: StateFlow<CookUiState> =
        mutableState.fedBy(
            combine(recipes.recipe(recipeId), settings.settings, language) { stored, app, language ->
                // A recipe deleted while it is cooked stays on the page to the end.
                val recipe = stored ?: mutableState.value.recipe
                val amountsAt = scale.takeIf { app.amountsInSteps }
                val steps = recipe?.let { stepReader.read(it, app.measureSystem, language, amountsAt) }.orEmpty()
                mutableState.update {
                    it.copy(
                        recipe = recipe,
                        steps = steps,
                        measures = app.measureSystem,
                        ingredientsInSteps = app.ingredientsInSteps,
                        showNextStep = app.showNextStep,
                        keepScreenOn = app.keepScreenOn,
                        error = if (recipe == null) AromaError.NotFound() else null,
                    )
                }
            }.flowOn(Dispatchers.Default),
            combine(ownTimers, timers.exactAlarms) { own, exact ->
                mutableState.update { it.copy(exactAlarmHint = !exact && own.any(CookingTimer::isRunning)) }
            },
        )

    fun readIn(locale: Locale) {
        language.value = locale
    }

    fun startTimer(seconds: Int, label: String) {
        mutableState.value.recipe?.let { timers.start(it, seconds, label) }
    }

    fun toggleIngredient(index: Int) {
        val checked = mutableState.value.checkedIngredients.let { if (index in it) it - index else it + index }
        saved[CHECKED] = checked.toIntArray()
        mutableState.update { it.copy(checkedIngredients = checked) }
    }

    fun setIngredientsInSteps(shown: IngredientsInSteps) = change { settings.change { it.copy(ingredientsInSteps = shown) } }

    fun toggleTimer(id: Long) = timers.toggle(id)

    fun dismissTimer(id: Long) = timers.dismiss(id)

    fun useExactAlarms() = timers.useExactAlarms()

    /** Only a real rating ends Home's reminder; no stars take the rating back. */
    fun rate(stars: Int) =
        changeRecipe { recipe ->
            recipes.rate(recipe.id, stars)
            if (stars > 0) reminder.clear(recipe.id)
        }

    /** Home asks for a rating later, unless the recipe has one. */
    fun finished() = changeRecipe { recipe -> if (recipe.rating == null) reminder.cooked(recipe.id) }

    /** A recipe cooked once counts once, however often the button is tapped. */
    fun markCooked() {
        val recipe = mutableState.value.recipe ?: return
        if (marking?.isActive == true || mutableState.value.markedCooked) return
        marking =
            viewModelScope.launch {
                attempt { recipes.cooked(recipe.id) }
                    .onSuccess {
                        saved[MARKED] = true
                        mutableState.update { it.copy(markedCooked = true, markError = null) }
                    }.onError { error -> mutableState.update { it.copy(markError = error) } }
            }
    }

    private fun changeRecipe(block: suspend (Recipe) -> Unit) {
        mutableState.value.recipe?.let { recipe -> change { block(recipe) } }
    }

    private companion object {
        const val CHECKED = "checked"
        const val MARKED = "marked"
    }
}

/** Rounded up, so a timer shows 0:01 until it is really done. */
private fun CookingTimer.toUi(now: Long) = CookTimerUi(id, label, (remaining(now) + 999) / 1000, isRunning, durationMillis / 1000)
