package app.aroma.core.format

import app.aroma.core.model.Ingredient
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MeasureConversionTest {
    private fun metric(text: String, scale: Double = 1.0): String =
        IngredientFormatter.format(Ingredient("i", note = text), scale, Locale.US, MeasureSystem.Metric).toPlainText()

    @Test
    fun `cups, ounces and pounds become grams and millilitres in the steps a scale or jug shows`() =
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
        ).forEach { (written, shown) -> assertEquals(written, shown, metric(written)) }

    @Test
    fun `scaling happens before converting, so amounts are rounded once`() =
        assertEquals("225 g butter", metric("1/2 cup butter", scale = 2.0))
}
