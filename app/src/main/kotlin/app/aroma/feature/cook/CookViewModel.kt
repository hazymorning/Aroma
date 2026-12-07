package app.aroma.feature.cook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.reminder.RatingReminder
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.SettingsRepository
import app.aroma.timer.CookingTimer
import app.aroma.timer.CookingTimers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CookViewModel(
    private val recipeId: String,
    scale: Double,
    private val recipes: RecipeRepository,
    private val timers: CookingTimers,
    private val settings: SettingsRepository,
    private val reminder: RatingReminder,
    private val saved: SavedStateHandle,
) : ViewModel() {
    val keepScreenOn: StateFlow<Boolean> =
        settings.settings
            .map { it.keepScreenOn }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val base = MutableStateFlow(CookUiState(scale = scale))

    /** The recipe's timers as they count down, kept out of [state] so that it does not change every second. */
    val ticking: StateFlow<List<CookTimerUi>> =
        combine(base, timers.timers, timers.now) { state, all, now ->
            all.filter { it.recipeName == state.recipe?.name }.map { it.toUi(now) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<CookUiState> =
        combine(
            base,
            timers.timers,
            settings.settings,
            saved.getStateFlow(CHECKED, IntArray(0)).map { it.toSet() },
        ) { state, all, prefs, checked ->
            state.copy(
                exactAlarmHint = all.any { it.isRunning && it.recipeName == state.recipe?.name } && !timers.canUseExactAlarms,
                ingredientsInSteps = prefs.ingredientsInSteps,
                amountsInSteps = prefs.amountsInSteps,
                showNextStep = prefs.showNextStep,
                measures = prefs.measureSystem,
                checkedIngredients = checked,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), base.value)

    init {
        viewModelScope.launch {
            recipes.recipe(recipeId).collect { recipe ->
                base.update {
                    it.copy(
                        recipe = recipe ?: it.recipe,
                        isLoading = false,
                        error = if (recipe == null && it.recipe == null) AromaError.NotFound() else null,
                    )
                }
            }
        }
    }

    fun startTimer(seconds: Int, label: String) {
        val name = base.value.recipe?.name ?: return
        timers.start(seconds, label, name)
    }

    /** Kept in saved state so checked ingredients survive process death until cook mode closes. */
    fun toggleIngredient(index: Int) {
        val checked = saved.get<IntArray>(CHECKED)?.toSet().orEmpty()
        saved[CHECKED] = (if (index in checked) checked - index else checked + index).toIntArray()
    }

    fun setIngredientsInSteps(shown: IngredientsInSteps) = viewModelScope.launch { settings.setIngredientsInSteps(shown) }

    fun toggleTimer(id: Long) = timers.toggle(id)

    fun dismissTimer(id: Long) = timers.dismiss(id)

    fun useExactAlarms() = timers.useExactAlarms()

    /** Only a real rating clears Home's reminder; 0 clears the rating itself. */
    fun rate(stars: Int) {
        val recipe = base.value.recipe ?: return
        viewModelScope.launch {
            attempt { recipes.rate(recipe.id, stars) }.onSuccess {
                base.update { it.copy(ratedHere = stars > 0) }
                if (stars > 0) reminder.clear(recipe.id)
            }
        }
    }

    /** Schedules Home's rating reminder unless the recipe is already rated. */
    fun finished() {
        val recipe = base.value.recipe ?: return
        if (base.value.ratedHere || recipe.rating != null) return
        viewModelScope.launch { reminder.cooked(recipe) }
    }

    /** Records a cook in the history and updates the last-cooked date. */
    fun markCooked() {
        val recipe = base.value.recipe ?: return
        viewModelScope.launch {
            attempt { recipes.cooked(recipe.id) }
                .onSuccess { base.update { it.copy(markedCooked = true, markFailed = false) } }
                .onFailure { base.update { it.copy(markFailed = true) } }
        }
    }
}

private const val CHECKED = "checked"

/** Seconds are rounded up so a timer shows 0:01 until it is really done. */
private fun CookingTimer.toUi(now: Long) = CookTimerUi(id, label, (remaining(now) + 999) / 1000, isRunning, durationMillis / 1000)
