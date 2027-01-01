package app.aroma.feature.cook

import app.aroma.core.model.Recipe
import app.aroma.data.cooking.Cooking
import app.aroma.data.cooking.CurrentCooking
import app.aroma.data.repository.RecipeRepository
import app.aroma.timer.CookingTimer
import app.aroma.timer.CookingTimers
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** What the cook ended, with the timers that were stopped, so that it can go on after all. */
class EndedCooking(val cooking: Cooking, val timers: List<CookingTimer>)

@OptIn(ExperimentalCoroutinesApi::class)
class CookingBarViewModel(recipes: RecipeRepository, private val cooking: CurrentCooking, private val timers: CookingTimers) :
    AromaViewModel<Nothing>() {
    private val recipe: Flow<Recipe?> =
        cooking.current
            .map { it?.recipeId }
            .distinctUntilChanged()
            .flatMapLatest { id -> if (id == null) flowOf(null) else recipes.recipe(id) }

    /** The twelve hours can also end while Aroma stays open. */
    private val giveUpOld = everyMinute(cooking::giveUpOld)

    /** Nothing while no dish is being cooked. Once a timer has rung, it is about the timer's step. */
    val bar: StateFlow<CookingBarUi?> =
        combine(recipe, cooking.current, timers.timers, timers.now, giveUpOld) { recipe, now, all, time, _ ->
            if (recipe == null || recipe.id != now?.recipeId) return@combine null
            val timer = all.filter { it.recipeId == recipe.id }.next(time)?.toUi(time)
            val step = if (timer?.isFinished == true) timer.step else now.step
            CookingBarUi(
                recipeId = recipe.id,
                name = recipe.name,
                photo = recipe.photo,
                step = (step + 1).coerceAtMost(recipe.steps.size),
                steps = recipe.steps.size,
                timer = timer,
            )
        }.whileShown(null)

    /** A tap on the bar leads to the step it shows. */
    fun goOn(): Cooking? {
        val shown = bar.value ?: return null
        return cooking.of(shown.recipeId)?.copy(step = shown.step - 1)?.also(cooking::keep)
    }

    /** After the last page a dish is only kept for its timers. */
    fun stopTimer(id: Long) {
        timers.dismiss(id)
        val dish = cooking.current.value ?: return
        if (dish.finished && timers.timers.value.none { it.recipeId == dish.recipeId }) cooking.end(dish.recipeId)
    }

    fun end(): EndedCooking? {
        val ended = cooking.current.value ?: return null
        cooking.end(ended.recipeId)
        return EndedCooking(ended, timers.dismissAll { it.recipeId == ended.recipeId })
    }

    fun undo(ended: EndedCooking) {
        ended.timers.forEach(timers::restore)
        cooking.keep(ended.cooking)
    }
}

/** One that has rung comes first, then the one that rings next, and a paused one only if no other is left. */
private fun List<CookingTimer>.next(now: Long): CookingTimer? =
    minWithOrNull(compareBy({ it.remaining(now) > 0 }, { !it.isRunning }, { it.remaining(now) }))
