package app.aroma.testing

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.AppContainer
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.recipeTime
import app.aroma.core.model.MealType
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import app.aroma.feature.cook.CookViewModel
import app.aroma.feature.home.HomeViewModel
import app.aroma.feature.mealplan.MealPlanViewModel
import app.aroma.feature.pantry.PantryViewModel
import app.aroma.feature.recipe.RecipeViewModel
import app.aroma.feature.recipes.RecipesViewModel
import app.aroma.feature.shopping.ShoppingViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.MultipleFailureException
import org.junit.runners.model.Statement
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowPausedLooper
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.reflect.KClass

/**
 * View models on the real [AppContainer] of [TestApp]; the paused main looper runs only in [until] and [advanceBy].
 * Fails the test on any uncaught coroutine exception.
 */
class ScreenTest : TestRule {
    val clock: Clock = Clock.fixed(MONDAY_EVENING.atZone(ZoneId.systemDefault()).toInstant(), ZoneId.systemDefault())

    val app: TestApp get() = ApplicationProvider.getApplicationContext()
    val container: AppContainer get() = app.container

    private val looper = Shadow.extract<ShadowPausedLooper>(Looper.getMainLooper())
    private val viewModels = ViewModelStore()
    private val listening = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var opened = 0

    override fun apply(base: Statement, description: Description) =
        object : Statement() {
            override fun evaluate() {
                UncaughtExceptions.caught.clear()
                WorkManagerTestInitHelper.initializeTestWorkManager(app, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
                val failures = mutableListOf<Throwable>()
                try {
                    until { container.isReady.value }
                    base.evaluate()
                } catch (failure: Throwable) {
                    failures += failure
                } finally {
                    listening.cancel()
                    viewModels.clear()
                    container.scope.cancel()
                }
                failures += UncaughtExceptions.caught.map { AssertionError("A coroutine left this uncaught", it) }
                // Close last: cancelled work may still be finishing database calls.
                app.database.close()
                MultipleFailureException.assertEmpty(failures)
            }
        }

    /** Saves a recipe as the editor does, creating missing [categories] and [tags]; returns it as stored. */
    fun addRecipe(
        name: String,
        totalTime: String? = null,
        prepTime: String? = null,
        cookTime: String? = null,
        categories: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        ingredients: List<String> = emptyList(),
        steps: List<String> = emptyList(),
        rating: Double? = null,
        favorite: Boolean = false,
        lastCooked: LocalDate? = null,
        servings: Double = 4.0,
    ): Recipe =
        runBlocking {
            val recipe =
                Recipe(
                    id = "",
                    name = name,
                    totalTime = recipeTime(totalTime),
                    prepTime = recipeTime(prepTime),
                    cookTime = recipeTime(cookTime),
                    servings = servings,
                    rating = rating,
                    isFavorite = favorite,
                    lastCooked = lastCooked?.atTime(COOKED_AT)?.atZone(clock.zone)?.toInstant(),
                    categories = categories.map(Organizer::new),
                    tags = tags.map(Organizer::new),
                    ingredients = IngredientLines.read(ingredients),
                    steps = steps.map { Step(id = UUID.randomUUID().toString(), text = it) },
                )
            val id = container.recipes.add(recipe)
            checkNotNull(container.recipes.get(id))
        }

    /** Returns the new entry's id. */
    fun plan(date: LocalDate, recipe: Recipe, type: MealType = MealType.Dinner): String =
        runBlocking { container.mealPlans.add(date, type, recipe.id) }

    /** Creates a list of [items], checking those in [checked]; returns its id. */
    fun addList(name: String, vararg items: String, checked: Set<String> = emptySet()): String =
        runBlocking {
            val shopping = container.shopping
            val id = shopping.createList(name)
            items.forEach { shopping.add(id, it) }
            val list = checkNotNull(shopping.list(id).first())
            shopping.setChecked(id, list.items.filter { it.note in checked }.map { it.id }, checked = true)
            id
        }

    fun home() = open { HomeViewModel(recipes, organizers, mealPlans, shopping, settings, ratingReminder, clock) }

    fun recipes() = open { RecipesViewModel(recipes, organizers, cookbooks, clock = clock) }

    fun pantry() = open { PantryViewModel(pantry, organizers, settings, SavedStateHandle(), clock) }

    fun recipe(id: String) =
        open { RecipeViewModel(id, recipes, organizers, cookbooks, shopping, mealPlans, settings, reworks, aiSettings, SavedStateHandle()) }

    fun cook(id: String) =
        open {
            CookViewModel(id, 1.0, recipes, timers, settings, ratingReminder, SavedStateHandle())
        }.also { listen(it.state) }

    fun plan() = open { MealPlanViewModel(mealPlans, recipes, shopping, settings, clock) }

    fun shopping() = open { ShoppingViewModel(shopping, settings, mealPlans, recipes, clock) }

    /** Registers the model in a store that clears it when the test ends, like a closed screen. */
    private fun <VM : ViewModel> open(create: AppContainer.() -> VM): VM {
        val model = container.create()
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") // The factory only ever makes this model.
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T = model as T
            }
        ViewModelProvider.create(viewModels, factory)["screen-${++opened}", ViewModel::class]
        return model
    }

    /** Keeps [flow] collected, as a visible screen would. */
    private fun listen(flow: Flow<*>) {
        listening.launch { flow.collect {} }
    }

    /** Records what [flow] emits from now on. */
    fun <T> collect(flow: Flow<T>): List<T> {
        val seen = CopyOnWriteArrayList<T>()
        listening.launch { flow.collect { seen += it } }
        return seen
    }

    /** Runs due main-thread work until [done]; main-thread delays pass only with [advanceBy] or [clockRunning]. */
    fun until(clockRunning: Boolean = false, done: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT_MILLIS * NANOS_PER_MILLI
        while (true) {
            if (clockRunning) looper.idleFor(Duration.ofMillis(CLOCK_STEP_MILLIS)) else looper.idle()
            if (done()) return
            val left = (deadline - System.nanoTime()) / NANOS_PER_MILLI
            if (left <= 0) throw AssertionError("Gave up after $TIMEOUT_MILLIS ms")
            // Returns early when another thread posts to the main looper.
            looper.poll(minOf(left, POLL_MILLIS))
        }
    }

    fun <T> awaitState(state: StateFlow<T>, done: (T) -> Boolean): T {
        until { done(state.value) }
        return state.value
    }

    /** The first value of [flow], as a screen opened now sees it. */
    fun <T> now(flow: Flow<T>): T = runBlocking { withTimeout(TIMEOUT_MILLIS) { flow.first() } }

    /** Advances the main looper's clock, running due work. */
    fun advanceBy(millis: Long) = looper.idleFor(Duration.ofMillis(millis))

    private companion object {
        val COOKED_AT: LocalTime = LocalTime.of(19, 0)
        const val TIMEOUT_MILLIS = 5_000L
        const val POLL_MILLIS = 5L
        const val CLOCK_STEP_MILLIS = 50L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
