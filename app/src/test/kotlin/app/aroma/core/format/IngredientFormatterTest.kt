package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class IngredientFormatterTest {
    private val locale = Locale.GERMANY

    private fun ingredient(quantity: Double = 0.0, unit: IngredientUnit? = null, food: IngredientFood? = null, note: String = "") =
        Ingredient("i", null, quantity, unit, food, note)

    private fun format(ingredient: Ingredient, scale: Double = 1.0, system: MeasureSystem = MeasureSystem.AsWritten) =
        IngredientFormatter.format(ingredient, scale, locale, system)

    @Test
    fun `free text scales its leading amount, a range at both ends, and moves the unit into the measure`() {
        val oil = format(ingredient(note = "2 EL Olivenöl"), scale = 2.0)
        assertEquals("4 EL", oil.measureText())
        assertEquals("Olivenöl", oil.text)
        val potatoes = format(ingredient(note = "3-4 Kartoffeln"), scale = 2.0)
        assertEquals("6–8", potatoes.measureText())
        assertEquals("Kartoffeln", potatoes.text)
        assertEquals("4–6 EL Öl", format(ingredient(note = "2 bis 3 EL Öl"), scale = 2.0).toPlainText())
        assertEquals("4–6 tbsp oil", format(ingredient(note = "2 to 3 tbsp oil"), scale = 2.0).toPlainText())
    }
}
