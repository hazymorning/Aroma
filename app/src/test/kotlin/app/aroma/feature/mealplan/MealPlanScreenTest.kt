package app.aroma.feature.mealplan

import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeSummary
import app.aroma.testing.FakeMealie
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class MealPlanScreenTest {
    @get:Rule
    val screen = ScreenTest()

    private val mealie get() = screen.mealie

    @Test
    fun `removing a meal says so even to a page that starts listening only afterwards`() {
        mealie.plan(WEDNESDAY, mealie.addRecipe("Linsensuppe"))
        val plan = screen.plan()
        val shown = screen.awaitState(plan.state) { state -> state.days.any { it.entries.isNotEmpty() } }
        val meal = shown.days.flatMap { it.entries }.single()

        plan.delete(meal)
        // The plan is read anew only once the page has said so.
        screen.until { mealie.planned.isEmpty() && mealie.requests("GET", "/api/households/mealplans").size == 2 }
        val messages = screen.collect(plan.events)
        screen.until { messages.isNotEmpty() }

        assertEquals(listOf(MealPlanEvent.Removed(meal)), messages)
    }

    @Test
    fun `a dish planned here goes on to offer its ingredients`() {
        val dish = summary(mealie.addRecipe("Linsensuppe"))
        val plan = screen.plan()
        val messages = screen.collect(plan.events)

        plan.add(WEDNESDAY, MealType.Dinner, dish, "", "")
        screen.until { messages.isNotEmpty() }

        assertEquals(listOf(MealPlanEvent.Planned(WEDNESDAY, dish)), messages)
    }

    @Test
    fun `a dish put back after removing it offers nothing, nor one planned with the offer turned off`() {
        val dish = summary(mealie.addRecipe("Linsensuppe"))
        val plan = screen.plan()
        val messages = screen.collect(plan.events)
        screen.until { mealie.requests("GET", "/api/households/mealplans").isNotEmpty() }

        plan.restore(MealPlanEntry(1, WEDNESDAY, MealType.Dinner, "", "", dish))
        // The plan is read anew right before anything would be offered.
        screen.until { mealie.planned.size == 1 && mealie.requests("GET", "/api/households/mealplans").size == 2 }
        runBlocking { screen.container.settings.setOfferShopping(false) }
        plan.add(THURSDAY, MealType.Dinner, dish, "", "")
        screen.until { mealie.planned.size == 2 && mealie.requests("GET", "/api/households/mealplans").size == 3 }

        assertEquals(emptyList<MealPlanEvent>(), messages)
    }

    private fun summary(recipe: FakeMealie.Recipe) =
        RecipeSummary(
            id = recipe.id,
            slug = recipe.slug,
            name = recipe.name,
            description = "",
            image = null,
            totalTime = null,
            prepTime = null,
            cookTime = null,
            servings = 4.0,
            rating = null,
            categories = emptyList(),
            tags = emptyList(),
        )

    private companion object {
        val WEDNESDAY: LocalDate = LocalDate.of(2026, 11, 25)
        val THURSDAY: LocalDate = WEDNESDAY.plusDays(1)
    }
}
