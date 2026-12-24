package app.aroma.feature.recipe

import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class RecipeYieldTest {
    @Test
    fun `a yield is scaled with the recipe, at both ends of a range, but not the size of a tin`() =
        listOf(
            "ca. 24 Stück" to "ca. 48 Stück",
            "12 to 14 cookies" to "24–28 cookies",
            "Serves 4 to 6" to "Serves 8–12",
            "1 1/2 loaves" to "3 loaves",
            "¾ Blech" to "1 ½ Blech",
            "4 Portion(en)" to null,
            "ein Blech" to null,
            "Springform 26 cm" to "Springform 26 cm",
            "Makes one 9-inch pie" to "Makes one 9-inch pie",
            "Blech 30 x 40 cm" to "Blech 30 x 40 cm",
            "9x13 pan" to "9x13 pan",
            "2 x 500 g Brote" to "4 x 500 g Brote",
            "12 x 50 g Brötchen" to "24 x 50 g Brötchen",
        ).forEach { (written, doubled) ->
            val shown = RecipeYield(4.0, written).line(scale = 2.0, Locale.GERMANY)
            assertEquals(written, doubled, shown?.replace(NARROW_NO_BREAK_SPACE, ' '))
        }

    @Test
    fun `the stepper counts in the unit of a yield only if that restates the servings`() =
        listOf(
            Triple(1.0, "1 Blech", "Blech"),
            Triple(0.5, "1/2 Blech", "Blech"),
            Triple(4.0, "4 to 6 cookies", null),
            Triple(4.0, "Serves 4 to 6", null),
            Triple(4.0, "4 Portion(en)", null),
        ).forEach { (servings, written, unit) -> assertEquals(written, unit, RecipeYield(servings, written).stepperUnit) }
}
