package app.aroma.feature.mealplan

import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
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
class MealPlanScreenTest {
    @get:Rule
    val screen = ScreenTest()

    private fun planned() = screen.now(screen.container.mealPlans.range(WEDNESDAY.minusDays(2), DAYS))

    @Test
    fun `a first recipe added while the plan is open is there to pick`() {
        val plan = screen.plan()
        // The sheet to plan a meal opens, which starts its search.
        plan.onSearchChange("")
        screen.until(clockRunning = true) { !plan.search.value.hasRecipes && !plan.search.value.isLoading }

        screen.addRecipe("Linsensuppe")

        screen.until(clockRunning = true) {
            plan.search.value.results
                .isNotEmpty()
        }
        assertEquals(
            listOf("Linsensuppe"),
            plan.search.value.results
                .map { it.name },
        )
        assertTrue(plan.search.value.hasRecipes)
    }

    @Test
    fun `removing a meal says so even to a page that starts listening only afterwards`() {
        screen.plan(WEDNESDAY, screen.addRecipe("Linsensuppe"))
        val plan = screen.plan()
        val shown = screen.awaitState(plan.state) { state -> state.days.any { it.entries.isNotEmpty() } }
        val meal = shown.days.flatMap { it.entries }.single()

        plan.remove(meal)
        screen.awaitState(plan.state) { state -> state.days.all { it.entries.isEmpty() } }
        val messages = screen.collect(plan.events)
        screen.until { messages.isNotEmpty() }

        assertEquals(listOf(MealPlanEvent.Removed(meal)), messages)
        assertEquals(emptyList<MealPlanEntry>(), planned())
    }

    @Test
    fun `a dish planned here goes on to offer its ingredients`() {
        val dish = screen.addRecipe("Linsensuppe").summary
        val plan = screen.plan()
        val messages = screen.collect(plan.events)

        plan.add(WEDNESDAY, MealType.Dinner, dish, "", "")
        screen.until { messages.isNotEmpty() }

        assertEquals(listOf(MealPlanEvent.Planned(WEDNESDAY, dish)), messages)
    }

    @Test
    fun `a dish put back after removing it offers nothing, nor one planned with the offer turned off`() {
        val dish = screen.addRecipe("Linsensuppe").summary
        val plan = screen.plan()
        val messages = screen.collect(plan.events)
        screen.awaitState(plan.state) { !it.isLoading }

        plan.restore(MealPlanEntry("put-back", WEDNESDAY, MealType.Dinner, "", "", dish))
        screen.until { planned().size == 1 }
        runBlocking { screen.container.settings.setOfferShopping(false) }
        plan.add(THURSDAY, MealType.Dinner, dish, "", "")
        screen.until { planned().size == 2 }
        // Long enough for an offer to arrive, if there were one.
        screen.advanceBy(OFFER_WAIT_MILLIS)

        assertEquals(emptyList<MealPlanEvent>(), messages)
        assertEquals(listOf("put-back"), planned().filter { it.date == WEDNESDAY }.map { it.id })
    }

    private companion object {
        const val DAYS = 7L
        const val OFFER_WAIT_MILLIS = 1_000L

        val WEDNESDAY: LocalDate = LocalDate.of(2026, 11, 25)
        val THURSDAY: LocalDate = WEDNESDAY.plusDays(1)
    }
}
