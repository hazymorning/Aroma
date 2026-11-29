package app.aroma.data

import app.aroma.data.repository.PantryIndex
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class PantryIndexTest {
    @get:Rule
    val screen = ScreenTest()

    private val mealie get() = screen.mealie
    private val pantry get() = screen.container.pantry

    /** Reads the index anew, as the pantry's page does as it opens, and waits until it has. */
    private fun refresh(): PantryIndex {
        val done = AtomicBoolean(false)
        screen.container.scope.launch {
            pantry.refresh()
            done.set(true)
        }
        screen.until { done.get() }
        return pantry.index.value
    }

    private fun fetched(slug: String) = mealie.requests("GET", "/api/recipes/$slug").size

    private fun PantryIndex.labels(name: String) = recipes.single { it.summary.name == name }.needs.map { it.label }

    @Test
    fun `the index reads every recipe once, then only what changed`() {
        mealie.addRecipe("Frittata", ingredients = listOf("4 Eier", "1 Zucchini", "100 g Feta"))
        val fritters = mealie.addRecipe("Puffer", ingredients = listOf("2 Zucchini", "1 Ei", "3 EL Mehl"))

        val first = refresh()
        assertEquals(setOf("Frittata", "Puffer"), first.recipes.mapTo(mutableSetOf()) { it.summary.name })
        assertEquals(listOf("Eier", "Zucchini", "Feta"), first.labels("Frittata"))
        assertEquals(2, first.total)
        assertEquals(2, first.read)
        assertEquals(1 to 1, fetched("frittata") to fetched("puffer"))

        refresh()
        assertEquals(1 to 1, fetched("frittata") to fetched("puffer"))

        mealie.change(fritters, listOf("2 Zucchini", "1 Ei", "100 g Feta"))
        val changed = refresh()
        assertEquals(1 to 2, fetched("frittata") to fetched("puffer"))
        assertEquals(listOf("Zucchini", "Ei", "Feta"), changed.labels("Puffer"))
    }

    @Test
    fun `out of reach, the index is the one the phone kept`() {
        mealie.addRecipe("Frittata", ingredients = listOf("4 Eier", "1 Zucchini"))
        refresh()
        // As after a new start: nothing in memory, the copy in the phone's cache.
        pantry.forget()
        screen.loseNetwork()

        val offline = refresh()
        assertTrue(offline.isOffline)
        assertEquals(listOf("Eier", "Zucchini"), offline.labels("Frittata"))
    }

    @Test
    fun `signing out leaves nothing of the index`() {
        mealie.addRecipe("Frittata", ingredients = listOf("4 Eier", "1 Zucchini"))
        refresh()

        screen.container.signOut()
        screen.until { screen.container.sessions.current == null && pantry.index.value == PantryIndex() }
    }
}
