package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.Staple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PantryNeedsTest {
    private fun line(text: String) = Ingredient(id = text, note = text)

    private fun needs(text: String) = Pantry.needs(listOf(line(text)))

    @Test
    fun `a food behind a bracket, a comma or another food's purpose is needed`() =
        listOf(
            "2 cups (250 g) flour" to listOf("flour"),
            "1 (14 oz) can chopped tomatoes" to listOf("chopped tomatoes"),
            "1 Stück(e) Ingwer" to listOf("Ingwer"),
            "1 TL, gestr. Salz" to listOf("gestr. Salz"),
            "2 EL Öl zum Braten und 400 g Tomaten" to listOf("Öl", "Tomaten"),
            "4 boneless, skinless chicken breasts" to listOf("skinless chicken breasts"),
        ).forEach { (text, foods) -> assertEquals(text, foods, needs(text).map { it.label }) }

    @Test
    fun `the note names the food if the food itself does not`() {
        val chicken = Ingredient(id = "chicken", quantity = 4.0, food = IngredientFood("boneless"), note = "skinless chicken breasts")
        assertTrue(Pantry.atHand(chicken, listOf("chicken"), staples = emptySet()))
        assertFalse(Pantry.atHand(chicken, listOf("rice"), staples = emptySet()))
    }

    @Test
    fun `breadcrumbs are no flour, and coffee, protein or gelatine powder no spice`() {
        fun atHand(text: String) = Pantry.atHand(line(text), have = emptyList(), staples = Staple.entries.toSet())

        listOf(
            "100 g Paniermehl",
            "2 EL Semmelmehl",
            "50 g Weckmehl",
            "1 EL Kaffeepulver",
            "30 g Eiweißpulver",
            "2 EL Eipulver",
            "1 Pck. Gelatinepulver",
        ).forEach { assertFalse(it, atHand(it)) }
        listOf("250 g Allzweckmehl", "1 TL Salbeipulver").forEach { assertTrue(it, atHand(it)) }
    }
}
