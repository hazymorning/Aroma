package app.aroma.core.format

import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadyTimeTest {
    private fun recipe(total: RecipeTime? = null, prep: RecipeTime? = null, cook: RecipeTime? = null) =
        RecipeSummary("id", "Name", totalTime = total, prepTime = prep, cookTime = cook, servings = 2.0)

    private fun text(time: String) = RecipeTime(text = time)

    @Test
    fun `the total counts, or else preparation and cooking together, in minutes where the recipe has them`() {
        assertEquals(25, recipe(total = RecipeTime(minutes = 25, text = "1 hour")).readyMinutes())
        assertEquals(80, recipe(total = text("1:20 h")).readyMinutes())
        assertEquals(35, recipe(prep = RecipeTime(minutes = 10), cook = text("25 min")).readyMinutes())
    }

    @Test
    fun `a recipe is quick by the end of its range, and never without a time it can read`() {
        assertTrue(recipe(total = text("30 minutes")).isReadyWithin(30))
        assertFalse(recipe(total = text("25-35 Minuten")).isReadyWithin(30))
        assertFalse(recipe(total = text("schnell")).isReadyWithin(30))
        assertNull(recipe().readyMinutes())
        assertFalse(recipe().isReadyWithin(30))
    }
}
