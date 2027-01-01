package app.aroma.feature.cook

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.RecipeQuery
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class MarkCookedTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `a double tap on cooked counts once`() {
        val id = screen.addRecipe("Linsensuppe").id
        val cooking =
            with(screen.container) {
                CookViewModel(id, 1.0, Locale.GERMANY, recipes, cooking, timers, settings, ratingReminder, SavedStateHandle())
            }
        cooking.viewModelScope.launch { cooking.state.collect {} }
        until { cooking.state.value.recipe != null }

        repeat(2) { cooking.markCooked() }

        until { cooking.state.value.timesCooked == 1 }
        assertEquals(listOf(1, 0), listOf(1, 2).map { times -> cookedAtLeast(times) })
        cooking.viewModelScope.cancel()
    }

    private fun cookedAtLeast(times: Int): Int =
        runBlocking {
            screen.container.recipes
                .read(RecipeQuery(cookedAtLeast = times))
                .size
        }
}
