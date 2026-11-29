package app.aroma.feature.pantry

import app.aroma.core.model.Fit
import app.aroma.core.model.Meal
import app.aroma.core.model.Staple
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class PantryScreenTest {
    @get:Rule
    val screen = ScreenTest()

    private val mealie get() = screen.mealie

    private fun addRecipes() {
        mealie.addRecipe(
            "Frittata",
            categories = listOf("Abendessen"),
            ingredients = listOf("4 Eier", "1 Zucchini", "100 g Feta", "Salz und Pfeffer"),
        )
        mealie.addRecipe("Puffer", categories = listOf("Abendessen"), ingredients = listOf("2 Zucchini", "1 Ei", "3 EL Mehl", "2 EL Öl"))
        mealie.addRecipe(
            "Zucchinikuchen",
            categories = listOf("Nachtisch"),
            ingredients = listOf("2 Zucchini", "3 Eier", "200 g Zucker", "250 g Mehl"),
        )
        mealie.addRecipe("Linsensuppe", ingredients = listOf("200 g rote Linsen", "1 Zwiebel"))
    }

    /** The page once it has read every recipe. */
    private fun opened(): PantryViewModel {
        val pantry = screen.pantry()
        screen.awaitState(pantry.state) { it.isLoaded && it.total != null && !it.isReading }
        return pantry
    }

    private fun PantryUiState.names() = matches.map { it.recipe.name }

    @Test
    fun `tapping what is at hand shows what goes with it, the best first`() {
        addRecipes()
        val pantry = opened()
        // Both in three recipes: of two as often used, the first by name comes first.
        val offered =
            pantry.state.value.words
                .map { it.name }
        assertEquals(listOf("Eier", "Zucchini"), offered.take(2))

        pantry.toggle("Zucchini")
        pantry.toggle("Eier")
        pantry.toggle("Feta")
        val state = screen.awaitState(pantry.state) { it.have.size == 3 && it.matches.isNotEmpty() }

        assertEquals(listOf("Frittata", "Puffer", "Zucchinikuchen"), state.names())
        assertEquals(listOf(Fit.Ready, Fit.Almost, Fit.Almost), state.matches.map { it.fit })
        assertEquals(listOf("Mehl"), state.matches[1].missing)
        assertEquals(listOf("Zucchini", "Eier", "Feta"), state.have)
        // A word tapped stays where it stood, chosen now.
        assertEquals(offered, state.words.map { it.name })
        assertEquals(setOf("Zucchini", "Eier", "Feta"), state.words.filter { it.chosen }.mapTo(mutableSetOf()) { it.name })
    }

    @Test
    fun `typing offers the foods of the recipes, and done takes the first`() {
        addRecipes()
        val pantry = opened()

        // Typed fast, letter by letter: what shows is always what was typed last, never an earlier state of it.
        listOf("z", "zu", "zuc").forEach(pantry::onQueryChange)
        assertEquals("zuc", pantry.state.value.query)
        val typed = screen.awaitState(pantry.state) { state -> state.words.map { it.name } == listOf("Zucchini", "Zucker") }
        assertEquals("zuc", typed.query)

        pantry.add()
        val added = screen.awaitState(pantry.state) { it.have.isNotEmpty() }
        assertEquals(listOf("Zucchini"), added.have)
        assertEquals("", added.query)

        pantry.onQueryChange("Feta und Mehl")
        pantry.add()
        assertEquals(listOf("Zucchini", "Feta", "Mehl"), screen.awaitState(pantry.state) { it.have.size == 3 }.have)

        // A word offered for what is typed, tapped, is what it was typed for.
        pantry.onQueryChange("zuc")
        screen.awaitState(pantry.state) { state -> state.words.map { it.name } == listOf("Zucker") }
        pantry.toggle("Zucker")
        val tapped = screen.awaitState(pantry.state) { it.have.size == 4 }
        assertEquals("", tapped.query)
    }

    @Test
    fun `the words offered keep their places while the page is open, also as recipes change`() {
        addRecipes()
        val pantry = opened()
        val offered =
            pantry.state.value.words
                .map { it.name }
        // Three recipes more with onions would make them the most used, were the words worked out anew.
        repeat(3) { mealie.addRecipe("Zwiebelkuchen $it", ingredients = listOf("4 Zwiebeln", "200 g Speck")) }
        pantry.refresh()
        screen.awaitState(pantry.state) { it.recipes == 7 && !it.isRefreshing }

        assertEquals(
            offered,
            pantry.state.value.words
                .map { it.name },
        )
    }

    @Test
    fun `a kind of dish narrows the recipes to those filed under it`() {
        addRecipes()
        val pantry = opened()
        pantry.toggle("Zucchini")
        assertEquals(listOf(Meal.Dinner, Meal.Dessert), screen.awaitState(pantry.state) { it.matches.isNotEmpty() }.meals)

        pantry.chooseMeal(Meal.Dessert)
        assertEquals(listOf("Zucchinikuchen"), screen.awaitState(pantry.state) { it.meal == Meal.Dessert }.names())
    }

    @Test
    fun `what is at hand holds for the day, and clearing it can be undone`() {
        addRecipes()
        val pantry = opened()
        val events = screen.collect(pantry.events)
        pantry.toggle("Zucchini")
        pantry.toggle("Feta")
        val today = LocalDate.now(screen.clock)
        screen.until {
            runBlocking {
                screen.container.settings.settings
                    .first()
            }.pantryOn(today) == listOf("Zucchini", "Feta")
        }

        pantry.clear()
        screen.until { events.isNotEmpty() }
        assertEquals(listOf(PantryEvent.Cleared(listOf("Zucchini", "Feta"))), events)
        screen.awaitState(pantry.state) { it.have.isEmpty() }

        pantry.restore((events.single() as PantryEvent.Cleared).before)
        assertEquals(listOf("Zucchini", "Feta"), screen.awaitState(pantry.state) { it.have.isNotEmpty() }.have)
    }

    @Test
    fun `a staple chosen counts as there in every recipe`() {
        addRecipes()
        val pantry = opened()
        pantry.toggle("Zucchini")
        pantry.toggle("Eier")
        assertEquals(
            Fit.Almost,
            screen
                .awaitState(pantry.state) { it.matches.isNotEmpty() }
                .matches
                .single { it.recipe.name == "Puffer" }
                .fit,
        )

        pantry.toggleStaple(Staple.Flour)
        val floured = screen.awaitState(pantry.state) { Staple.Flour in it.staples }
        assertEquals(Fit.Ready, floured.matches.single { it.recipe.name == "Puffer" }.fit)
    }
}
