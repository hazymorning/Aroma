package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class IngredientFormatterTest {
    private fun shown(line: String, scale: Double = 1.0): IngredientLine =
        IngredientFormatter.format(Ingredient("i", note = line), scale, Locale.GERMANY)

    @Test
    fun `free text scales its leading amount, a range at both ends, and moves the unit into the measure`() {
        val oil = shown("2 EL Olivenöl", scale = 2.0)
        assertEquals("4 EL", oil.measureText())
        assertEquals("Olivenöl", oil.text)
        val potatoes = shown("3-4 Kartoffeln", scale = 2.0)
        assertEquals("6–8", potatoes.measureText())
        assertEquals("Kartoffeln", potatoes.text)
        assertEquals("4–6 EL Öl", shown("2 bis 3 EL Öl", scale = 2.0).toPlainText())
        assertEquals("4–6 tbsp oil", shown("2 to 3 tbsp oil", scale = 2.0).toPlainText())
    }

    @Test
    fun `the same amount in brackets is scaled with the first, the size of a can is not`() {
        assertEquals("3 cups (376 g) flour", shown("1 1/2 cups (188 g) flour", scale = 2.0).toPlainText())
        assertEquals("4 Dosen (400 g) Tomaten", shown("2 Dosen (400 g) Tomaten", scale = 2.0).toPlainText())
        assertEquals("2 kg (2000 g) Mehl", shown("1 kg (1.000 g) Mehl", scale = 2.0).toPlainText())
        assertEquals("400 g (2 Becher) Schmand", shown("200 g (1 Becher) Schmand", scale = 2.0).toPlainText())
        assertEquals("500 ml (2 cups) milk", shown("250 ml (1 cup) milk", scale = 2.0).toPlainText())
    }

    @Test
    fun `a unit has the form that goes with its number, and with the higher one of two`() {
        listOf(
            "3 Prise Salz" to "3 Prisen",
            "½ Prisen Salz" to "½ Prise",
            "½-1 Tassen Milch" to "½–1 Tasse",
            "1-2 Zehe Knoblauch" to "1–2 Zehen",
            "1/4-1/2 cups sugar" to "¼–½ cup",
            "2 cup flour" to "2 cups",
            "2 Tube Tomatenmark" to "2 Tuben",
            "2 tube polenta" to "2 tubes",
            "250 g Mehl" to "250 g",
        ).forEach { (line, measure) -> assertEquals(line, measure, shown(line).measure.withPlainSpaces()) }
    }

    @Test
    fun `the amount of a line is found where it was written`() {
        listOf(
            "250 g Mehl" to "250 g",
            " 2 bis 3 EL  Öl" to "2 bis 3 EL",
            "1 ½ TL Backpulver" to "1 ½ TL",
            "3-4 Kartoffeln" to "3-4",
            "🌾 1.000 g Mehl" to "1.000 g",
            "250 g" to "250",
            "2. Zucker" to null,
            "Salz" to null,
            "" to null,
        ).forEach { (line, amount) -> assertEquals(line, amount, IngredientFormatter.amountIn(line)?.let(line::substring)) }
    }

    @Test
    fun `an amount as written keeps its value, a scaled one becomes the nearest fraction`() {
        listOf(
            "0,1 l Sahne" to "0,1 l Sahne",
            "0,4 l Milch" to "0,4 l Milch",
            "1,1 kg Mehl" to "1,1 kg Mehl",
            "0,33 l Bier" to "⅓ l Bier",
            "1,5 kg Kartoffeln" to "1 ½ kg Kartoffeln",
            "1,02 l Wasser" to "1,02 l Wasser",
            "0,015 kg Hefe" to "0,015 kg Hefe",
            "0,005 l Rum" to "0,005 l Rum",
            "12,25 kg Mehl" to "12,25 kg Mehl",
            "112,5 g Butter" to "112,5 g Butter",
        ).forEach { (written, shown) -> assertEquals(shown, shown(written).toPlainText()) }
        assertEquals("⅛ l Sahne", shown("0,2 l Sahne", scale = 0.5).toPlainText())
        assertEquals("133 g Mehl", shown("400 g Mehl", scale = 1.0 / 3).toPlainText())
        // On a shopping list, amounts worked out for other servings are stored as they are.
        val butter = Ingredient("i", quantity = 125 * 3 / 8.0, unit = IngredientUnit("g"), food = IngredientFood("Butter"))
        assertEquals("47 g Butter", IngredientFormatter.format(butter, 1.0, Locale.GERMANY).toPlainText())
    }

    @Test
    fun `units stand in the measure in every spelling`() =
        listOf(
            "200 grams flour" to "200 grams",
            "500 g  Mehl" to "500 g",
            "1 litre stock" to "1 litre",
            "2 fl. oz milk" to "2 fl. oz",
            "1 Pfund Hackfleisch" to "1 Pfund",
            "2 Zehen Knoblauch" to "2 Zehen",
            "1 Hackfleischbällchen" to "1",
        ).forEach { (line, measure) -> assertEquals(line, measure, shown(line).measureText()) }
}
