package app.aroma.feature.cook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.format.StepReader
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.cooking.Cooking
import app.aroma.data.cooking.CurrentCooking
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
import java.time.LocalDate
import java.util.Locale

/**
 * A dish counts as being cooked once a step was turned, an ingredient ticked or a timer started, not when its first step
 * was only looked at. On the last page it is done, unless one of its timers still runs.
 */
class CookViewModel(
    private val recipeId: String,
    private val scale: Double,
    locale: Locale,
    private val recipes: RecipeRepository,
    private val cooking: CurrentCooking,
    private val timers: CookingTimers,
    private val settings: SettingsRepository,
    private val reminder: RatingReminder,
    private val saved: SavedStateHandle,
) : AromaViewModel<Nothing>() {
    private val language = MutableStateFlow(locale)
    private val stepReader = StepReader()
    private val ownTimers = timers.timers.map { all -> all.filter { it.recipeId == recipeId } }
    private val begun = cooking.of(recipeId)
    private val mutableState =
        MutableStateFlow(
            CookUiState(
                scale = scale,
                cookedOn = saved.get<Long>(COOKED_ON)?.let(LocalDate::ofEpochDay),
                timesCooked = saved[TIMES] ?: 0,
            ),
        )

    /** Where the cook was, if the dish is already being cooked. */
    val firstStep: Int = begun?.step ?: 0
    private var step = firstStep
    private var ticked = begun?.ticked ?: saved.get<Array<String>>(TICKED)?.toSet().orEmpty()
    private var finished = begun?.finished == true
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
                        checkedIngredients = recipe.placesOf(ticked),
                        steps = steps,
                        measures = app.measureSystem,
                        ingredientsInSteps = app.ingredientsInSteps,
                        showNextStep = app.showNextStep,
                        keepScreenOn = app.keepScreenOn,
                        error = if (recipe == null) AromaError.NotFound() else null,
                    )
                }
            }.flowOn(Dispatchers.Default),
            combine(ownTimers, timers.canRing, timers.exactAlarms) { own, ring, exact ->
                val hint = if (!ring) AlarmHint.Silent else AlarmHint.Late.takeUnless { exact }
                mutableState.update { it.copy(alarmHint = hint.takeIf { own.any(CookingTimer::isRunning) }) }
            },
        )

    init {
        // A timer that rang the last time has nothing to do with this one.
        if (begun == null) timers.dismissAll { it.recipeId == recipeId && it.remaining(timers.now.value) == 0L }
        if (begun != null && begun.scale != scale) cooking.keep(begun.copy(scale = scale))
    }

    fun readIn(locale: Locale) {
        language.value = locale
    }

    fun turnedTo(page: Int) {
        val lastStep = mutableState.value.steps.lastIndex
        step = page.coerceAtMost(lastStep)
        finished = page > lastStep
        if (isDone()) cooking.end(recipeId) else keep()
        if (finished) remindToRate()
    }

    private fun isDone() = finished && timers.lastRingsIn(recipeId) == 0L

    /** The last timer can have rung, or been stopped, after the last page was reached. A paused one is of no use after that. */
    override fun onCleared() {
        if (!isDone()) return
        cooking.end(recipeId)
        timers.dismissAll { it.recipeId == recipeId && !it.isRunning }
    }

    fun startTimer(step: Int, seconds: Int, label: String) {
        val recipe = mutableState.value.recipe ?: return
        timers.start(recipe, step, seconds, label)
        keep()
    }

    fun toggleIngredient(index: Int) {
        val recipe = mutableState.value.recipe
        val id = recipe?.ingredients?.getOrNull(index)?.id ?: return
        ticked = if (id in ticked) ticked - id else ticked + id
        saved[TICKED] = ticked.toTypedArray()
        mutableState.update { it.copy(checkedIngredients = it.recipe.placesOf(ticked)) }
        keep()
    }

    private fun keep() {
        if (mutableState.value.cookedOn == null) cooking.keep(Cooking(recipeId, scale, step, ticked, finished))
    }

    fun setIngredientsInSteps(shown: IngredientsInSteps) = change { settings.change { it.copy(ingredientsInSteps = shown) } }

    fun toggleTimer(id: Long) = timers.toggle(id)

    fun addMinute(id: Long) = timers.addMinute(id)

    fun dismissTimer(id: Long): CookingTimer? = timers.dismiss(id)

    fun restoreTimer(timer: CookingTimer) = timers.restore(timer)

    fun followPermissions() = timers.followPermissions()

    /** Only a real rating ends Home's reminder; no stars take the rating back. */
    fun rate(stars: Int) =
        changeRecipe { recipe ->
            recipes.rate(recipe.id, stars)
            if (stars > 0) reminder.clear(recipe.id)
        }

    /** Home asks for a rating later, unless the recipe has one. */
    private fun remindToRate() = changeRecipe { recipe -> if (recipe.rating == null) reminder.cooked(recipe.id) }

    /** A recipe cooked once counts once, however often the button is tapped. */
    fun markCooked() {
        val recipe = mutableState.value.recipe ?: return
        if (marking?.isActive == true || mutableState.value.cookedOn != null) return
        marking =
            viewModelScope.launch {
                attempt { recipes.cooked(recipe.id) }
                    .onSuccess { times ->
                        val today = LocalDate.now()
                        saved[COOKED_ON] = today.toEpochDay()
                        saved[TIMES] = times
                        cooking.end(recipeId)
                        mutableState.update { it.copy(cookedOn = today, timesCooked = times, markError = null) }
                    }.onError { error -> mutableState.update { it.copy(markError = error) } }
            }
    }

    private fun changeRecipe(block: suspend (Recipe) -> Unit) {
        mutableState.value.recipe?.let { recipe -> change { block(recipe) } }
    }

    private companion object {
        const val TICKED = "ticked"
        const val COOKED_ON = "cookedOn"
        const val TIMES = "timesCooked"
    }
}

private fun Recipe?.placesOf(ticked: Set<String>): Set<Int> {
    val ingredients = this?.ingredients.orEmpty()
    return ingredients.indices.filterTo(mutableSetOf()) { ingredients[it].id in ticked }
}

/** Rounded up, so a timer shows 0:01 until it is really done. */
internal fun CookingTimer.toUi(now: Long) =
    CookTimerUi(id, step, seconds, label, (remaining(now) + 999) / 1000, isRunning, durationMillis / 1000)
