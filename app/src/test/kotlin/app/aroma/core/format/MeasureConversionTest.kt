package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MeasureConversionTest {
    private val english = Locale.US

    private fun line(text: String, system: MeasureSystem, scale: Double = 1.0, locale: Locale = english) =
        IngredientFormatter.format(Ingredient("i", null, 0.0, null, null, text), scale, locale, system)

    private fun free(text: String, system: MeasureSystem, scale: Double = 1.0, locale: Locale = english) =
        line(text, system, scale, locale).toPlainText()

    private fun assertConverts(system: MeasureSystem, cases: List<Pair<String, String>>) =
        cases.forEach { (written, shown) -> assertEquals(written, shown, free(written, system)) }

    /** Mealie 3.13+ sends a unit's standard; a null [standard] mimics an older server. */
    private fun unit(name: String, quantity: Double? = null, standard: String? = null) =
        IngredientUnit(name, null, "", null, useAbbreviation = false, useFraction = true, quantity, standard)

    @Test
    fun `cups, ounces and pounds become grams and millilitres in the steps a scale or jug shows`() =
        assertConverts(
            MeasureSystem.Metric,
            listOf(
                // Whole grams below 10, then steps of 5, 10, 25 and 50.
                "1/4 oz active dry yeast" to "7 g active dry yeast",
                "2 oz pancetta" to "55 g pancetta",
                "1 lb ground beef" to "450 g ground beef",
                "1 1/2 lbs potatoes" to "675 g potatoes",
                "2 1/2 lb flour" to "1.15 kg flour",
                // Cups become grams for foods of known weight, volumes for liquids.
                "1 cup flour" to "120 g flour",
                "1 c. sugar" to "200 g sugar",
                "1 Tasse Mehl" to "120 g Mehl",
                "1 stick butter" to "115 g butter",
                "6 cups water" to "1.45 l water",
                // Stay volumes: kosher salt brands differ twofold in weight, whole walnuts by a quarter.
                "1 cup kosher salt" to "240 ml kosher salt",
                "1 cup walnuts" to "240 ml walnuts",
                // A German Pfund is 500 g.
                "1 Pfund Hackfleisch" to "500 g Hackfleisch",
            ),
        )

    @Test
    fun `scaling happens before converting, so amounts are rounded once`() =
        assertEquals("225 g butter", free("1/2 cup butter", MeasureSystem.Metric, scale = 2.0))
}
