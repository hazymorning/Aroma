package app.aroma.feature.recipes

import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.RecipeSort
import app.aroma.core.model.RecipeSummary
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class RecipesScreenTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `quick recipes show at once, each recipe once`() {
        // Every fifth is quick.
        val quick = (0 until RECIPES).filter { it % 5 == 0 }
        repeat(RECIPES) { number -> screen.addRecipe("Rezept $number", totalTime = if (number in quick) "20 min" else "1 h") }
        val library = screen.recipes()
        screen.awaitState(library.state) { it.recipes.size == RECIPES }

        library.toggleQuick()
        val shown = screen.awaitState(library.state) { state -> state.recipes.all { it.number() in quick } }

        assertEachOnce(shown)
        assertEquals(quick.sorted(), shown.recipes.map { it.number() }.sorted())
    }

    @Test
    fun `a search finds a recipe by any part of its name, by its ingredients and by what it is filed under`() {
        screen.addRecipe("Linsensuppe", ingredients = listOf("200 g rote Linsen"), categories = listOf("Suppen"))
        screen.addRecipe("Gnocchi mit Salbeibutter", ingredients = listOf("500 g Gnocchi", "50 g Butter"), tags = listOf("Schnell"))
        val library = screen.recipes()
        screen.awaitState(library.state) { it.recipes.size == 2 }

        library.assertFinds("suppe", "Linsensuppe")
        library.assertFinds("salbei", "Gnocchi mit Salbeibutter")
        library.assertFinds("butter", "Gnocchi mit Salbeibutter")
        library.assertFinds("Suppen", "Linsensuppe")
        library.assertFinds("schnell", "Gnocchi mit Salbeibutter")
        library.assertFinds("Kuchen")
    }

    /** Searches for [query] and waits for [names] to be found, in that order. */
    private fun RecipesViewModel.assertFinds(query: String, vararg names: String) {
        onQueryChange(query)
        screen.advanceBy(SETTLE_MILLIS)
        val expected = names.toList()
        runCatching { screen.until { state.value.recipes.map { it.name } == expected } }
            .onFailure { assertEquals(query, expected, state.value.recipes.map { it.name }) }
    }

    @Test
    fun `every filter and order lights the filter's dot, the kind of dish too`() {
        screen.addRecipe("Linsensuppe", categories = listOf("Abendessen", "Suppen"), tags = listOf("Vegan"))
        val library = screen.recipes()
        val loaded = screen.awaitState(library.state) { it.categories.isNotEmpty() && it.tags.isNotEmpty() }
        assertFalse(loaded.filter.hasFiltersOrSort)

        val filters: Map<String, RecipesViewModel.() -> Unit> =
            mapOf(
                "a meal" to { toggleMeal(Meal.Dinner) },
                "favourites" to { toggleFavorites() },
                "quick" to { toggleQuick() },
                "cooked long ago" to { toggleLongAgo() },
                "a category" to { toggleOrganizer(OrganizerKind.Category, loaded.categories.first { it.name == "Suppen" }) },
                "a tag" to { toggleOrganizer(OrganizerKind.Tag, loaded.tags.single()) },
                "another order" to { setSort(RecipeSort.Name) },
            )
        filters.forEach { (filter, choose) ->
            library.choose()
            assertTrue(filter, library.state.value.filter.hasFiltersOrSort)
            library.resetFilters()
            assertFalse(filter, library.state.value.filter.hasFiltersOrSort)
        }
    }

    @Test
    fun `the filter offers the categories that are no kind of dish, which have a choice of their own`() {
        screen.addRecipe("Linsensuppe", categories = listOf("Abendessen", "Suppen"))
        val library = screen.recipes()
        val loaded = screen.awaitState(library.state) { it.categories.size == 2 }

        assertEquals(listOf("Suppen"), loaded.choices(OrganizerKind.Category).map { it.name })
    }

    @Test
    fun `the cookbooks lead the library while nothing is searched or narrowed`() {
        val soup = screen.addRecipe("Linsensuppe", totalTime = "20 min", categories = listOf("Suppen"))
        runBlocking { screen.container.cookbooks.create("Suppen", "", FilingChoice(categoryIds = soup.categories.map { it.id })) }
        val library = screen.recipes()
        val shown = screen.awaitState(library.state) { it.cookbooks.isNotEmpty() && it.recipes.isNotEmpty() }
        assertTrue(shown.showsCookbooks)
        assertEquals(1, shown.cookbooks.single().recipeCount)

        library.toggleQuick()
        assertFalse("narrowed", library.state.value.showsCookbooks)
        library.resetFilters()
        library.setSort(RecipeSort.Name)
        assertTrue("ordered only", library.state.value.showsCookbooks)
        library.onQueryChange("Linsen")
        assertFalse("searched", library.state.value.showsCookbooks)
    }

    @Test
    fun `resetting the filters starts over with the newest first`() {
        screen.addRecipe("Linsensuppe", totalTime = "20 min")
        screen.addRecipe("Apfelkuchen", totalTime = "1 h")
        val library = screen.recipes()
        screen.awaitState(library.state) { it.recipes.size == 2 }
        library.toggleQuick()
        library.setSort(RecipeSort.Name)
        screen.awaitState(library.state) { it.recipes.size == 1 }

        library.resetFilters()
        val reset = screen.awaitState(library.state) { it.recipes.size == 2 }

        assertEquals(RecipeFilter(), reset.filter)
        assertEquals(listOf("Apfelkuchen", "Linsensuppe"), reset.recipes.map { it.name })
    }

    /** A recipe twice in the grid is the same key twice, which ends the app. */
    private fun assertEachOnce(state: RecipesUiState) {
        val ids = state.recipes.map { it.id }
        assertEquals(ids.distinct(), ids)
    }

    private fun RecipeSummary.number() = name.substringAfter(' ').toInt()

    private companion object {
        const val RECIPES = 230

        /** Longer than the search waits for typing to settle. */
        const val SETTLE_MILLIS = 300L
    }
}
