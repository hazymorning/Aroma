package app.aroma.data.cooking

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.StoredValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import java.time.Clock
import kotlin.time.Duration.Companion.hours

/** The [step] the cook is at, counted from 0, and the ids of the ingredients [ticked] off. */
@Serializable
data class Cooking(
    val recipeId: String,
    val scale: Double = 1.0,
    val step: Int = 0,
    val ticked: Set<String> = emptySet(),
    /** The cook has come to the last page, so only the timers still keep it. */
    val finished: Boolean = false,
    /** When it is given up, unless something more is done for it, in milliseconds since 1970. */
    val until: Long = 0,
)

/**
 * The dish that is being cooked, one at a time. It is kept when cook mode is left and when Aroma is closed, until it is
 * done, its recipe is deleted or nothing has been done for it for twelve hours.
 */
class CurrentCooking(
    dataStore: DataStore<Preferences>,
    private val recipes: RecipeRepository,
    private val clock: Clock,
    private val scope: CoroutineScope,
    /** In how many milliseconds the last timer that runs for a recipe rings. */
    private val lastRingsIn: (recipeId: String) -> Long,
) {
    private val stored = StoredValue(dataStore, "cooking", Cooking.serializer())
    private val mutableCurrent = MutableStateFlow<Cooking?>(null)
    val current: StateFlow<Cooking?> = mutableCurrent.asStateFlow()

    /** Goes on with what was being cooked when Aroma was closed. */
    suspend fun load() {
        mutableCurrent.value = stored.read()
        giveUpOld()
        scope.launch { current.collect(stored::write) }
        scope.launch { followRecipe() }
    }

    fun of(recipeId: String): Cooking? = current.value?.takeIf { it.recipeId == recipeId }

    /** For as many servings as it is being cooked, or else for as many as the recipe is written for. */
    fun scaleOf(recipeId: String): Double = of(recipeId)?.scale ?: 1.0

    /** Takes the place of any other dish. The twelve hours begin now, or when its last timer has rung. */
    fun keep(cooking: Cooking) {
        mutableCurrent.value = cooking.copy(until = clock.millis() + lastRingsIn(cooking.recipeId) + KEPT.inWholeMilliseconds)
    }

    /** Leaves another dish alone that has been begun meanwhile. */
    fun end(recipeId: String) = mutableCurrent.update { it?.takeIf { cooking -> cooking.recipeId != recipeId } }

    fun giveUpOld() = mutableCurrent.update { it?.takeIf { cooking -> clock.millis() < cooking.until } }

    fun forget() {
        mutableCurrent.value = null
    }

    /** The recipe can be deleted or lose steps while it is cooked, here or in Mealie. */
    private suspend fun followRecipe() =
        current.map { it?.recipeId }.distinctUntilChanged().collectLatest { id ->
            if (id != null) recipes.recipe(id).collect { recipe -> fit(id, lastStep = recipe?.steps.orEmpty().lastIndex) }
        }

    private fun fit(recipeId: String, lastStep: Int) =
        mutableCurrent.update { cooking ->
            when {
                cooking?.recipeId != recipeId -> cooking
                lastStep < 0 -> null
                else -> cooking.copy(step = cooking.step.coerceAtMost(lastStep))
            }
        }

    private companion object {
        val KEPT = 12.hours
    }
}
