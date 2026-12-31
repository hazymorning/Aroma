package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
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
    fun `the lines that lack something are found by their place, and a list names their foods`() {
        val lines = listOf("250 g Nudeln", "1 TL Salz", "100 g Butter und 30 g Pinienkerne", "Basilikum nach Belieben").map(::line)
        val missing = Pantry.missing(lines, have = listOf("Nudeln"), staples = Staple.DEFAULT)
        assertEquals(mapOf(2 to listOf("Butter", "Pinienkerne")), missing)

        fun listed(vararg items: String) = Pantry.listed(missing.getValue(2), items.map { item(it) }, recipes = emptyList())
        assertEquals(setOf("Butter"), listed("1 Stück Butter", "2 l Milch"))
        assertEquals(setOf("Butter", "Pinienkerne"), listed(lines[2].note))
    }

    @Test
    fun `an item that came back from Mealie as one text still names the food of its recipe`() {
        val foods = listOf("Feta", "Butter", "Butter beans")
        val salad = PantryRecipe(RecipeSummary("salad", "Salat"), Pantry.needs(foods.map(::line)))

        fun listed(item: String) = Pantry.listed(foods, listOf(item(item, recipe = "Salat")), listOf(salad))
        assertEquals(setOf("Feta"), listed("200 g Feta zerbröselt"))
        assertEquals(setOf("Butter beans"), listed("400 g Butter beans drained"))
    }

    private fun item(text: String, recipe: String? = null) =
        ShoppingItem(id = text, listId = "list", note = text, recipeNames = listOfNotNull(recipe))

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
