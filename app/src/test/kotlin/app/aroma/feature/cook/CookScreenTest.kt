package app.aroma.feature.cook

import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class CookScreenTest {
    @get:Rule
    val screen = ScreenTest()

    private fun ratingOf(id: String) = screen.now(screen.container.recipes.recipe(id))?.rating

    @Test
    fun `the stars at the end are kept as the recipe's rating`() {
        val soup = screen.addRecipe("Linsensuppe")
        val cook = screen.cook(soup.id)
        val shown = screen.awaitState(cook.state) { it.recipe != null }
        assertNull(shown.recipe?.rating)

        cook.rate(4)
        screen.until { ratingOf(soup.id) != null }
        assertEquals(4.0, ratingOf(soup.id))
        screen.awaitState(cook.state) { it.recipe?.rating == 4.0 }
    }

    @Test
    fun `a dish finished without stars is rated from the card on Home, which then goes`() {
        val soup = screen.addRecipe("Linsensuppe")
        val cook = screen.cook(soup.id)
        screen.awaitState(cook.state) { it.recipe != null }
        cook.finished()

        val home = screen.home()
        screen.awaitState(home.state) { it.toRate?.recipeId == soup.id }
        home.rateCooked(5)
        val card = home.state.value.toRate
        assertEquals(5, card?.stars)

        // The card lingers until the stars visibly fill, so let the clock run.
        screen.until(clockRunning = true) { home.state.value.toRate == null }
        assertEquals(5.0, ratingOf(soup.id))
    }

    @Test
    fun `marking a dish cooked notes it in its history and as cooked last`() {
        val soup = screen.addRecipe("Linsensuppe")
        val cook = screen.cook(soup.id)
        screen.awaitState(cook.state) { it.recipe != null }

        cook.markCooked()

        screen.awaitState(cook.state) { it.markedCooked }
        val kept = checkNotNull(screen.now(screen.container.recipes.recipe(soup.id)))
        assertNotNull(kept.lastCooked)
        val history =
            runBlocking {
                screen.app.database
                    .recipes()
                    .cooked(soup.id)
            }
        assertEquals(listOf(kept.lastCooked?.toEpochMilli()), history.map { it.cookedAt })
    }
}
