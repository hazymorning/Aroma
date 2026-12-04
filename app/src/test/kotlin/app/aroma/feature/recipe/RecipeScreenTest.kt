package app.aroma.feature.recipe

import app.aroma.core.model.MealType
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
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class RecipeScreenTest {
    @get:Rule
    val screen = ScreenTest()

    private fun kept(id: String) = screen.now(screen.container.recipes.recipe(id))

    @Test
    fun `stars taken back leave the recipe unrated, and the page offers to put them back`() {
        val soup = screen.addRecipe("Linsensuppe", rating = 4.0)
        val page = screen.recipe(soup.id)
        val shown = screen.awaitState(page.state) { it.recipe != null }
        assertEquals(4.0, shown.userRating)

        page.rate(0)
        val unrated = screen.awaitState(page.state) { it.userRating == null }
        assertNull(unrated.recipe?.rating)
        assertNull(kept(soup.id)?.rating)

        // The offer to put the stars back reaches a page that starts listening only now.
        val messages = screen.collect(page.events)
        screen.until { messages.isNotEmpty() }
        assertEquals(listOf(RecipeEvent.Unrated(4)), messages)
    }

    @Test
    fun `the menu shows the recipe pressed last`() {
        val gnocchi = screen.addRecipe("Gnocchi")
        val soup = screen.addRecipe("Linsensuppe")
        val menu = screen.recipe(gnocchi.id)
        screen.awaitState(menu.state) { it.recipe?.id == gnocchi.id }

        menu.show(soup.id)

        assertEquals("Linsensuppe", screen.awaitState(menu.state) { it.recipe?.id == soup.id }.recipe?.name)
    }

    @Test
    fun `deleting from the menu removes the recipe pressed last, not the one pressed before`() {
        val gnocchi = screen.addRecipe("Gnocchi")
        val soup = screen.addRecipe("Linsensuppe")
        val menu = screen.recipe(gnocchi.id)
        screen.awaitState(menu.state) { it.recipe?.id == gnocchi.id }
        menu.show(soup.id)
        screen.awaitState(menu.state) { it.recipe?.id == soup.id }

        menu.delete()
        screen.until { kept(soup.id) == null }

        assertNotNull(kept(gnocchi.id))
    }

    @Test
    fun `undoing an unsave saves that recipe again, even once the menu shows another`() {
        val gnocchi = screen.addRecipe("Gnocchi", favorite = true)
        val soup = screen.addRecipe("Linsensuppe")
        val menu = screen.recipe(gnocchi.id)
        screen.awaitState(menu.state) { it.isFavorite }
        menu.toggleFavorite()
        screen.until { kept(gnocchi.id)?.isFavorite == false }
        menu.show(soup.id)
        screen.awaitState(menu.state) { it.recipe?.id == soup.id }

        val messages = screen.collect(menu.events)
        screen.until { messages.isNotEmpty() }
        menu.resave((messages.single() as RecipeEvent.Unsaved).recipe)

        screen.until { kept(gnocchi.id)?.isFavorite == true }
        assertEquals(false, kept(soup.id)?.isFavorite)
    }

    @Test
    fun `planning says so even to a page that starts listening only afterwards`() {
        val soup = screen.addRecipe("Linsensuppe")
        val page = screen.recipe(soup.id)
        screen.awaitState(page.state) { it.recipe != null }

        page.plan(WEDNESDAY, MealType.Dinner)
        screen.awaitState(page.state) { it.confirmed == QuickAction.Plan }
        val messages = screen.collect(page.events)
        screen.until { messages.isNotEmpty() }
        // The check on the button goes after a moment; nothing more is said.
        screen.advanceBy(CONFIRM_MILLIS)
        screen.awaitState(page.state) { it.confirmed == null }

        assertEquals(listOf(RecipeEvent.Planned(WEDNESDAY)), messages)
        val planned = screen.now(screen.container.mealPlans.range(WEDNESDAY, 1))
        assertEquals(listOf(WEDNESDAY to soup.id), planned.map { it.date to it.recipe?.id })
    }

    @Test
    fun `on the way to the list the staples and what was said today to be at hand start unticked`() {
        val frittata = screen.addRecipe("Frittata", ingredients = listOf("Salz und Pfeffer", "200 g Feta", "2 EL Olivenöl", "1 Zucchini"))
        runBlocking { screen.container.settings.setPantry(listOf("Zucchini"), LocalDate.now()) }
        val page = screen.recipe(frittata.id)
        // Worked out while a sheet shows it, as for anyone who listens.
        val seen = screen.collect(page.atHand)
        screen.until { seen.lastOrNull() != null }

        assertEquals(setOf(0, 2, 3), seen.last())
    }

    @Test
    fun `with no list yet, the ingredients go onto one made for them, and a new cookbook takes the recipe in`() {
        val soup = screen.addRecipe("Linsensuppe", ingredients = listOf("200 g rote Linsen", "1 Zwiebel"))
        val page = screen.recipe(soup.id)
        screen.awaitState(page.state) { it.recipe != null }

        page.addToList(null, setOf(0, 1))
        page.addToNewCookbook("Suppen")

        val books = screen.collect(page.cookbooks)
        screen.until { books.lastOrNull()?.any { it.held == true } == true }
        assertEquals(listOf("Suppen"), books.last()?.map { it.cookbook.name })
        assertEquals(listOf("Suppen"), kept(soup.id)?.tags?.map { it.name })
        val lists = screen.now(screen.container.shopping.lists())
        assertEquals(listOf("Shopping list"), lists.map { it.name })
        assertEquals(2, screen.now(screen.container.shopping.list(lists.single().id))?.items?.size)
    }

    private companion object {
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 11, 25)
        const val CONFIRM_MILLIS = 1_500L
    }
}
