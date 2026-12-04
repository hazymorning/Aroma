package app.aroma.data.repository

import app.aroma.core.model.MealType
import app.aroma.core.model.Recipe
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The plan on the phone: meals by day and time of day, moved, taken off and put back. */
@RunWith(RobolectricTestRunner::class)
class MealPlanRepositoryTest {
    private val data = LocalData()
    private val plan = data.mealPlans

    @After
    fun tearDown() = data.close()

    private suspend fun week() = plan.range(MONDAY, DAYS).first().map { Triple(it.date, it.type, it.recipe?.name ?: it.title) }

    @Test
    fun `the week comes by day and time of day, recipes and dishes of their own alike`() =
        runBlocking {
            val soup = data.recipes.add(Recipe(id = "", name = "Linsensuppe"))
            plan.add(WEDNESDAY, MealType.Dinner, soup)
            plan.add(WEDNESDAY, MealType.Breakfast, recipeId = null, title = " Müsli ", note = "mit Beeren")
            plan.add(MONDAY.plusDays(DAYS), MealType.Lunch, soup)

            assertEquals(
                listOf(Triple(WEDNESDAY, MealType.Breakfast, "Müsli"), Triple(WEDNESDAY, MealType.Dinner, "Linsensuppe")),
                week(),
            )
        }

    @Test
    fun `a meal moved shows where it went, and one taken off comes back as it was`() =
        runBlocking {
            val soup = data.recipes.add(Recipe(id = "", name = "Linsensuppe"))
            val id = plan.add(WEDNESDAY, MealType.Dinner, soup)

            plan.move(id, WEDNESDAY.plusDays(1), MealType.Lunch)
            assertEquals(listOf(Triple(WEDNESDAY.plusDays(1), MealType.Lunch, "Linsensuppe")), week())

            val entry = plan.range(MONDAY, DAYS).first().single()
            plan.delete(id)
            assertEquals(emptyList<Triple<LocalDate, MealType, String>>(), week())
            plan.restore(entry)
            assertEquals(listOf(entry), plan.range(MONDAY, DAYS).first())
        }

    @Test
    fun `a recipe deleted leaves the plan with it`() =
        runBlocking {
            val soup = data.recipes.add(Recipe(id = "", name = "Linsensuppe"))
            plan.add(WEDNESDAY, MealType.Dinner, soup)

            data.recipes.delete(soup)

            assertEquals(emptyList<Triple<LocalDate, MealType, String>>(), week())
        }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 11, 23)
        val WEDNESDAY: LocalDate = MONDAY.plusDays(2)
        const val DAYS = 7L
    }
}
