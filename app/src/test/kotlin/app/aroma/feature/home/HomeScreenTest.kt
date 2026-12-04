package app.aroma.feature.home

import app.aroma.core.model.Meal
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeSection
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class HomeScreenTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `on a Monday evening Home offers dinner, the quick dishes, the week and what is left to buy, each recipe once`() {
        val dinner = listOf("Abendessen")
        val soup = screen.addRecipe("Linsensuppe", totalTime = "1:20 h", categories = dinner)
        screen.addRecipe("Gnocchi", totalTime = "20 min", categories = dinner)
        screen.addRecipe("Curry", totalTime = "10–15 min", categories = dinner)
        screen.addRecipe("Ofengemüse", totalTime = "45 min", categories = dinner)
        screen.addRecipe("Schmorbraten", totalTime = "1:20 h", categories = dinner)
        screen.addRecipe("Risotto", totalTime = "ca. 2 Std.", categories = dinner)
        screen.addRecipe("Porridge", totalTime = "10 min", categories = listOf("Frühstück"))
        screen.addRecipe("Salat", prepTime = "15 min", cookTime = "10 min")
        screen.addRecipe("Rührei", totalTime = "5 Minuten")
        screen.addRecipe("Toast", totalTime = "10 min")
        screen.addRecipe("Brot", totalTime = "1 hour 20 minutes")
        screen.addRecipe("Pfannkuchen")
        screen.plan(WEDNESDAY, soup)
        screen.addList("Wocheneinkauf", "Milch", "Eier", "Mehl", checked = setOf("Mehl"))
        // Home counts what is left to buy where it shows the list, without the shopping tab ever opened.
        runBlocking { screen.container.settings.setHomeSection(HomeSection.Shopping, shown = true) }

        val home = screen.home()
        // Each part of Home follows its data, so it shows as soon as that is read.
        val state =
            screen.awaitState(home.state) {
                !it.isLoading && it.openItems > 0 && it.suggestions.size == 6 && it.quick.size == 6 && it.recent.isNotEmpty()
            }

        assertEquals(Greeting.Evening, state.greeting)
        assertEquals(Meal.Dinner, state.meal)
        assertTrue(state.suggestionsForMeal)
        assertEquals(setOf("Linsensuppe", "Gnocchi", "Curry", "Ofengemüse", "Schmorbraten", "Risotto"), state.suggestions.names())
        assertEquals(setOf("Gnocchi", "Curry", "Porridge", "Salat", "Rührei", "Toast"), state.quick.names())
        assertEquals(listOf(WEDNESDAY to "Linsensuppe"), state.week.map { it.date to it.recipe?.name })
        assertEquals(2, state.openItems)

        val shown = state.inspiration()
        assertTrue(shown.forToday.isNotEmpty() && shown.ideas.isNotEmpty() && shown.quick.isNotEmpty())
        assertNotNull(shown.newest)
        val ids = (shown.forToday + shown.ideas + shown.quick + listOfNotNull(shown.newest)).map { it.id }
        assertEquals(ids.distinct(), ids)

        val tonight = shown.forToday.first()
        home.planToday(tonight)
        val today = screen.awaitState(home.state) { it.todays.isNotEmpty() }.todays.single()
        assertEquals(Triple(MONDAY, MealType.Dinner, tonight.id), Triple(today.date, today.type, today.recipe?.id))
    }

    @Test
    fun `without recipes, Home invites the first one`() {
        val home = screen.home()
        val empty = screen.awaitState(home.state) { !it.isLoading }

        assertFalse(empty.hasRecipes)
        screen.addRecipe("Linsensuppe")
        screen.awaitState(home.state) { it.hasRecipes }
    }

    @Test
    fun `planning a suggestion for today says so even to a page that starts listening only afterwards`() {
        screen.addRecipe("Linsensuppe", categories = listOf("Abendessen"))
        val home = screen.home()
        val shown = screen.awaitState(home.state) { it.suggestions.isNotEmpty() }

        val soup = shown.suggestions.single()
        home.planToday(soup)
        // Home shows the plan anew only once it has said so.
        screen.awaitState(home.state) { it.todays.isNotEmpty() }
        val messages = screen.collect(home.events)
        screen.until { messages.isNotEmpty() }

        // As the settings have it unless the user turns it off, the soup's ingredients are offered next.
        assertEquals(listOf(HomeEvent.Planned(MONDAY, soup, offerShopping = true)), messages)
    }

    private fun List<RecipeSummary>.names() = mapTo(mutableSetOf()) { it.name }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 11, 23)
        val WEDNESDAY: LocalDate = MONDAY.plusDays(2)
    }
}
