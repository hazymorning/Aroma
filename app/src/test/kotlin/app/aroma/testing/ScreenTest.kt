package app.aroma.testing

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.aroma.AppContainer
import app.aroma.core.format.IngredientLines
import app.aroma.core.format.recipeTime
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class ScreenTest : TestRule {
    val container: AppContainer get() = ApplicationProvider.getApplicationContext<TestApp>().container

    override fun apply(base: Statement, description: Description) =
        object : Statement() {
            override fun evaluate() =
                failingOnUncaughtExceptions {
                    until { container.isReady.value }
                    base.evaluate()
                }
        }

    private fun failingOnUncaughtExceptions(test: () -> Unit) = runTest(timeout = Duration.INFINITE) { test() }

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
            checkNotNull(container.recipes.get(container.recipes.add(recipe)))
        }

    fun plan(date: LocalDate, recipe: Recipe): String = runBlocking { container.mealPlans.add(date, Meal.Dinner, recipe.id) }

    fun addList(name: String, vararg items: String): String =
        runBlocking { container.shopping.createList(name).also { container.shopping.add(it, items.toList()) } }
}

fun until(done: () -> Boolean) {
    val end = TimeSource.Monotonic.markNow() + 30.seconds
    while (true) {
        shadowOf(Looper.getMainLooper()).idle()
        if (done()) return
        check(end.hasNotPassedNow()) { "Gave up waiting" }
        Thread.sleep(1)
    }
}
