package app.aroma.feature.cook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.aroma.core.model.Recipe
import app.aroma.data.cooking.Cooking
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import app.aroma.timer.CookingTimer
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class KeepCookingTest {
    @get:Rule
    val screen = ScreenTest()

    private val soup by lazy { recipe("Linsensuppe") }
    private val bread by lazy { recipe("Brot") }
    private val cooked: Cooking? get() = screen.container.cooking.current.value
    private val timers: List<CookingTimer> get() = screen.container.timers.timers.value

    @Test
    fun `looking at the first step is not cooking yet`() {
        cook(soup) {}

        assertNull(cooked)
    }

    @Test
    fun `a turned step, a ticked ingredient and a started timer each count as cooking`() {
        val ways = listOf<CookViewModel.() -> Unit>({ turnedTo(1) }, { toggleIngredient(0) }, { startTimer(0, TEN_MINUTES, "Linsen") })
        ways.forEach { way ->
            cook(soup) { it.way() }
            assertEquals(soup.id, cooked?.recipeId)
            screen.container.cooking.forget()
        }
    }

    @Test
    fun `cook mode opens again where the cook was, with the ticks and the servings`() {
        cook(soup, scale = 2.0) {
            it.toggleIngredient(1)
            it.turnedTo(2)
        }

        cook(soup, screen.container.cooking.scaleOf(soup.id)) {
            assertEquals(2, it.firstStep)
            assertEquals(setOf(1), it.state.value.checkedIngredients)
            assertEquals(2.0, it.state.value.scale, 0.0)
        }
    }

    @Test
    fun `a tick stays with its ingredient when the recipe changes meanwhile`() {
        cook(soup) { it.toggleIngredient(1) }

        runBlocking { screen.container.recipes.change(soup.id) { it.copy(ingredients = it.ingredients.drop(1)) } }

        cook(soup) { assertEquals(setOf(0), it.state.value.checkedIngredients) }
    }

    @Test
    fun `on the last page the dish is done, and turning back goes on with it`() =
        cook(soup) {
            it.turnedTo(1)
            it.turnedTo(LAST_PAGE)
            assertNull(cooked)

            it.turnedTo(2)
            assertEquals(2, cooked?.step)
        }

    @Test
    fun `a timer that still runs keeps the dish after the last page`() {
        cook(soup) {
            it.startTimer(2, TEN_MINUTES, "Linsen")
            it.turnedTo(LAST_PAGE)
        }
        assertEquals(2, cooked?.step)

        cook(soup) { it.dismissTimer(timers.single().id) }
        assertNull(cooked)
    }

    @Test
    fun `a dish marked as cooked is done, also while a timer runs`() =
        cook(soup) { model ->
            model.startTimer(2, TEN_MINUTES, "Linsen")
            model.turnedTo(LAST_PAGE)

            model.markCooked()

            until { model.state.value.cookedOn != null }
            assertNull(cooked)
            model.turnedTo(1)
            assertNull(cooked)
        }

    @Test
    fun `another recipe takes the place of the first once it counts as cooking, and the timers of the first run on`() {
        cook(soup) { it.startTimer(0, TEN_MINUTES, "Linsen") }

        cook(bread) {}
        assertEquals(soup.id, cooked?.recipeId)

        cook(bread) { it.turnedTo(1) }
        assertEquals(bread.id, cooked?.recipeId)
        assertEquals(listOf(true), timers.map { it.isRunning })
    }

    @Test
    fun `a paused timer can go on after another dish was cooked in between`() {
        cook(soup) {
            it.startTimer(0, TEN_MINUTES, "Linsen")
            it.toggleTimer(timers.single().id)
        }

        cook(bread) { it.turnedTo(1) }

        cook(soup) { it.toggleTimer(timers.single().id) }
        assertEquals(listOf(true), timers.map { it.isRunning })
    }

    @Test
    fun `a timer that rang the last time is gone when the dish is cooked again`() {
        cook(soup) { it.startTimer(0, TEN_MINUTES, "Linsen") }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(10))
        until { timers.none { it.isRunning } }
        screen.container.cooking.end(soup.id)

        cook(soup) { assertEquals(emptyList<CookingTimer>(), timers) }
    }

    private fun recipe(name: String) =
        screen.addRecipe(name, ingredients = listOf("200 g Linsen", "1 Zwiebel"), steps = List(LAST_PAGE) { "Schritt $it" })

    /** Opens cook mode and leaves it again. */
    private fun cook(recipe: Recipe, scale: Double = 1.0, use: (CookViewModel) -> Unit) {
        val open = ViewModelStore()
        val create =
            viewModelFactory {
                initializer {
                    with(screen.container) {
                        val saved = SavedStateHandle()
                        CookViewModel(recipe.id, scale, Locale.GERMANY, recipes, cooking, timers, settings, ratingReminder, saved)
                    }
                }
            }
        val model = ViewModelProvider.create(open, create)[CookViewModel::class]
        model.viewModelScope.launch { model.state.collect {} }
        until { model.state.value.recipe != null }
        use(model)
        open.clear()
    }

    private companion object {
        /** After three steps. */
        const val LAST_PAGE = 3
        const val TEN_MINUTES = 600
    }
}
