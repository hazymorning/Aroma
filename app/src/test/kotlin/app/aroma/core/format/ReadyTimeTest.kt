package app.aroma.core.format

import app.aroma.core.model.RecipeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadyTimeTest {
    private fun minutes(total: RecipeTime? = null, prep: RecipeTime? = null, cook: RecipeTime? = null) = readyMinutes(total, prep, cook)

    private fun text(time: String) = RecipeTime(text = time)

    @Test
    fun `the total counts, or else preparation and cooking together, in minutes where the recipe has them`() {
        assertEquals(25, minutes(total = RecipeTime(minutes = 25, text = "1 hour")))
        assertEquals(80, minutes(total = text("1:20 h")))
        assertEquals(35, minutes(prep = RecipeTime(minutes = 10), cook = text("25 min")))
    }

    @Test
    fun `a recipe is quick by the end of its range, and never without a time it can read`() {
        assertEquals(30, minutes(total = text("30 minutes")))
        assertEquals(35, minutes(total = text("25-35 Minuten")))
        assertNull(minutes(total = text("schnell")))
        assertNull(minutes())
    }
}
