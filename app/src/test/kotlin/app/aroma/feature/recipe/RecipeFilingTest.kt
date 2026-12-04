package app.aroma.feature.recipe

import app.aroma.core.model.Cookbook
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Filing
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Filing a recipe under categories and tags from its page, and into cookbooks and out of them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class RecipeFilingTest {
    @get:Rule
    val screen = ScreenTest()

    private fun kept(id: String) = checkNotNull(screen.now(screen.container.recipes.recipe(id)))

    private fun open(id: String): RecipeViewModel {
        val page = screen.recipe(id)
        screen.awaitState(page.state) { it.recipe != null }
        return page
    }

    @Test
    fun `a tag named on the page is made and offered from then on, and a kind of dish files it under its category`() {
        val soup = screen.addRecipe("Linsensuppe", categories = listOf("Abendessen"))
        val page = open(soup.id)
        val organizers = screen.collect(page.organizers)
        screen.until { organizers.lastOrNull() != null }

        page.file(Filing(soup.categories, listOf(Organizer.new("Schnell"))))
        screen.until { kept(soup.id).tags.map { it.name } == listOf("Schnell") }
        screen.until { organizers.last()?.tags?.map { it.name } == listOf("Schnell") }

        val filed = Filing(emptyList(), kept(soup.id).tags).toggle(Meal.Lunch, organizers.last()!!.categories, "Mittagessen")
        page.file(filed)
        screen.until { kept(soup.id).categories.map { it.name } == listOf("Mittagessen") }
        assertEquals(setOf(Meal.Lunch), Filing(kept(soup.id).categories, emptyList()).meals)
    }

    @Test
    fun `a tap files the recipe into a cookbook of categories, and another takes it out`() {
        val soup = screen.addRecipe("Linsensuppe", categories = listOf("Abendessen"))
        val soups = runBlocking { screen.container.organizers.create(OrganizerKind.Category, "Suppen") }
        runBlocking { screen.container.cookbooks.create("Suppen", "", FilingChoice(categoryIds = listOf(soups.id))) }
        val page = open(soup.id)
        val books = screen.collect(page.cookbooks)
        screen.until { books.lastOrNull()?.singleOrNull()?.change != null }
        assertEquals(false, books.last()!!.single().held)

        page.toggleCookbook(books.last()!!.single())
        screen.until { books.last()!!.single().held == true }
        assertEquals(listOf("Abendessen", "Suppen"), kept(soup.id).categories.map { it.name }.sorted())

        page.toggleCookbook(books.last()!!.single())
        screen.until { books.last()!!.single().held == false }
        assertEquals(listOf("Abendessen"), kept(soup.id).categories.map { it.name })
    }

    @Test
    fun `a cookbook made without categories or tags gets a tag of its own name, which takes recipes in`() {
        val soup = screen.addRecipe("Linsensuppe")
        val id = runBlocking { screen.container.cookbooks.create("Wintersuppen", "Für kalte Tage", FilingChoice()) }
        val page = open(soup.id)
        val books = screen.collect(page.cookbooks)
        // Once the tags are known, the cookbook knows the one that takes the recipe in.
        screen.until { books.lastOrNull()?.singleOrNull()?.change != null }

        page.toggleCookbook(books.last()!!.single())

        screen.until { kept(soup.id).tags.map { it.name } == listOf("Wintersuppen") }
        val book = checkNotNull(runBlocking { screen.container.cookbooks.get(id) })
        assertEquals(FilingChoice(tagIds = kept(soup.id).tags.map { it.id }), FilingChoice.of(book.rule))
    }

    @Test
    fun `a cookbook that holds every recipe, or fills itself by a rule from Mealie, only says whether it holds the recipe`() {
        val filing = Filing(emptyList(), emptyList())

        val all = CookbookChoice.of(Cookbook("all", "Alles", rule = CookbookRule.Everything), filing, null, held = false)
        val best = CookbookChoice.of(Cookbook("best", "Die besten", rule = CookbookRule.Own), filing, null, held = true)

        assertEquals(true to null, all.held to all.change)
        assertEquals(true, best.held)
        assertNull(best.change)
    }
}
