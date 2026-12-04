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

/** Cook mode for the recipe [recipeId], at [scale]; the ingredients ticked off stay until it closes. */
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

    val state: StateFlow<CookUiState> =
        combine(
            base,
            timers.timers,
            timers.now,
            settings.settings,
            saved.getStateFlow(CHECKED, IntArray(0)),
        ) { state, all, now, prefs, checked ->
            val ownTimers = all.filter { it.recipeName == state.recipe?.name }
            state.copy(
                timers = ownTimers.map { it.toUi(now) },
                exactAlarmHint = ownTimers.any { it.isRunning } && !timers.canUseExactAlarms,
                ingredientsInSteps = prefs.ingredientsInSteps,
                amountsInSteps = prefs.amountsInSteps,
                showNextStep = prefs.showNextStep,
                measures = prefs.measureSystem,
                checkedIngredients = checked.toSet(),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), base.value)

    init {
        viewModelScope.launch {
            recipes.recipe(recipeId).collect { recipe ->
                base.update {
                    it.copy(
                        recipe = recipe ?: it.recipe,
                        userRating = recipe?.rating,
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

    /** Ticked off while cooking; kept until cook mode closes, even if Android ends the app meanwhile. */
    fun toggleIngredient(index: Int) {
        val checked = saved.get<IntArray>(CHECKED)?.toSet().orEmpty()
        saved[CHECKED] = (if (index in checked) checked - index else checked + index).toIntArray()
    }

    fun setIngredientsInSteps(shown: IngredientsInSteps) = viewModelScope.launch { settings.setIngredientsInSteps(shown) }

    fun toggleTimer(id: Long) = timers.toggle(id)

    fun dismissTimer(id: Long) = timers.dismiss(id)

    fun useExactAlarms() = timers.useExactAlarms()

    /** Only a rating ends the reminder; otherwise Home still asks later. 0 takes the rating back. */
    fun rate(stars: Int) {
        val recipe = base.value.recipe ?: return
        viewModelScope.launch {
            attempt { recipes.rate(recipe.id, stars) }.onSuccess {
                base.update { it.copy(ratedHere = stars > 0) }
                if (stars > 0) reminder.clear(recipe.id)
            }
        }
    }

    /** The last step is done: unless it was rated already, Home asks later how it tasted. */
    fun finished() {
        val recipe = base.value.recipe ?: return
        if (base.value.ratedHere || recipe.rating != null) return
        viewModelScope.launch { reminder.cooked(recipe) }
    }

    /** Notes that the recipe was cooked now, in its history and as when it was cooked last. */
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
private fun CookingTimer.toUi(now: Long) =
    CookTimerUi(
        id,
        label,
        (remaining(now) + 999) / 1000,
        isRunning,
        totalSeconds =
            durationMillis / 1000,
    )
