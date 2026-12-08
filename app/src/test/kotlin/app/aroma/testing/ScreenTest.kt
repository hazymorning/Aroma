package app.aroma.testing

import android.os.Looper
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.MultipleFailureException
import org.junit.runners.model.Statement
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowPausedLooper
import java.time.LocalDate
import java.util.UUID

/** Data on the real [AppContainer] of [TestApp], once it is ready. Fails the test on any uncaught coroutine exception. */
class ScreenTest : TestRule {
    val app: TestApp get() = ApplicationProvider.getApplicationContext()
    val container: AppContainer get() = app.container

    private val looper = Shadow.extract<ShadowPausedLooper>(Looper.getMainLooper())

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
                    container.scope.cancel()
                }
                failures += UncaughtExceptions.caught.map { AssertionError("A coroutine left this uncaught", it) }
                // Close last: cancelled work may still be finishing database calls.
                app.database.close()
                MultipleFailureException.assertEmpty(failures)
            }
        }

    /** Saves a recipe as the editor does, creating missing [categories]; returns it as stored. */
    fun addRecipe(
        name: String,
        totalTime: String? = null,
        categories: List<String> = emptyList(),
        ingredients: List<String> = emptyList(),
        steps: List<String> = emptyList(),
    ): Recipe =
        runBlocking {
            val recipe =
                Recipe(
                    id = "",
                    name = name,
                    totalTime = recipeTime(totalTime),
                    servings = 4.0,
                    categories = categories.map(Organizer::new),
                    ingredients = IngredientLines.read(ingredients),
                    steps = steps.map { Step(id = UUID.randomUUID().toString(), text = it) },
                )
            val id = container.recipes.add(recipe)
            checkNotNull(container.recipes.get(id))
        }

    /** Returns the new entry's id. */
    fun plan(date: LocalDate, recipe: Recipe): String = runBlocking { container.mealPlans.add(date, MealType.Dinner, recipe.id) }

    /** Creates a list of [items]; returns its id. */
    fun addList(name: String, vararg items: String): String =
        runBlocking {
            val id = container.shopping.createList(name)
            items.forEach { container.shopping.add(id, it) }
            id
        }

    /** Runs due main-thread work until [done]. */
    private fun until(done: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT_MILLIS * NANOS_PER_MILLI
        while (true) {
            looper.idle()
            if (done()) return
            val left = (deadline - System.nanoTime()) / NANOS_PER_MILLI
            if (left <= 0) throw AssertionError("Gave up after $TIMEOUT_MILLIS ms")
            // Returns early when another thread posts to the main looper.
            looper.poll(minOf(left, POLL_MILLIS))
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
        const val POLL_MILLIS = 5L
        const val NANOS_PER_MILLI = 1_000_000L
    }
}
