package app.aroma.feature.cook

import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Recipe
import app.aroma.data.cooking.Cooking
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class CookingBarTest {
    @get:Rule
    val screen = ScreenTest()

    private val soup by lazy { recipe("Linsensuppe") }
    private val timers get() = screen.container.timers

    @Test
    fun `ending stops the timers of the dish, and undo brings back all of it`() =
        whileCooking { model ->
            timers.start(recipe("Brot"), step = 0, seconds = 600, label = "Teig")
            timers.start(soup, step = 0, seconds = 1200, label = "Linsen")

            val ended = checkNotNull(model.end())

            until { model.bar.value == null }
            assertEquals(listOf("Teig"), timers.timers.value.map { it.label })

            model.undo(ended)

            until { model.shownTimer() == "Linsen" }
            assertEquals(2, model.shown.step)
            assertEquals(listOf(true, true), timers.timers.value.map { it.isRunning })
        }

    private fun recipe(name: String): Recipe = screen.addRecipe(name, steps = List(3) { "Schritt $it" })

    private val CookingBarViewModel.shown: CookingBarUi get() = checkNotNull(bar.value)

    private fun CookingBarViewModel.shownTimer(): String? = bar.value?.timer?.label

    /** The soup, at its second step. */
    private fun whileCooking(test: (CookingBarViewModel) -> Unit) {
        val model = with(screen.container) { CookingBarViewModel(recipes, cooking, timers) }
        model.viewModelScope.launch { model.bar.collect {} }
        screen.container.cooking.keep(Cooking(soup.id, step = 1))
        until { model.bar.value != null }
        test(model)
        model.viewModelScope.cancel()
    }
}
