package app.aroma.data.repository

import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.ShoppingList
import app.aroma.testing.LocalData
import app.aroma.testing.sampleRecipe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The shopping lists on the phone: what is added, ticked off, ordered and filed into aisles. */
@RunWith(RobolectricTestRunner::class)
class ShoppingRepositoryTest {
    private val data = LocalData()
    private val shopping = data.shopping

    @After
    fun tearDown() = data.close()

    private suspend fun list(id: String): ShoppingList = checkNotNull(shopping.list(id).first())

    /** A list with [items] in that order, the [checked] ones in the basket. */
    private suspend fun listWith(vararg items: String, checked: Set<String> = emptySet()): String {
        val id = shopping.createList("Wocheneinkauf")
        items.forEach { shopping.add(id, it) }
        shopping.setChecked(id, list(id).items.filter { it.note in checked }.map { it.id }, checked = true)
        return id
    }

    private suspend fun idOf(listId: String, note: String) = list(listId).items.single { it.note == note }.id

    @Test
    fun `the first list comes with the aisles of the app's language, and something to put on a list makes one where there is none`() =
        runBlocking {
            val made = shopping.listToFill(preferred = null)

            assertEquals(LocalData.LIST, made.name)
            assertEquals(LocalData.AISLES, list(made.id).aisles.map { it.name })
            assertEquals("the list there is is filled from then on", made, shopping.listToFill(preferred = "gone"))
            val second = shopping.createList("Party")
            assertEquals(LocalData.AISLES, list(second).aisles.map { it.name })
            assertEquals(shopping.listToFill(preferred = second).id, second)
        }

    @Test
    fun `everything open is ticked off at once, and put back as it was`() =
        runBlocking {
            val id = listWith("2 Avocados", "300 ml Milch", "Brot", "Zitrone", checked = setOf("Zitrone"))

            val changed = shopping.setChecked(id, list(id).items.map { it.id }, checked = true)

            assertEquals("the one ticked off already stays as it is", 3, changed.size)
            assertTrue(list(id).items.all { it.checked })
            shopping.setChecked(id, changed, checked = false)
            assertEquals(listOf(false, false, false, true), list(id).items.sortedBy { it.position }.map { it.checked })
        }

    @Test
    fun `what was ticked off leaves the list, and comes back as it was`() =
        runBlocking {
            val id = listWith("2 Avocados", "Brot", "Zitrone", checked = setOf("Zitrone"))

            val removed = shopping.clearChecked(id)

            assertEquals(1, removed.count)
            assertEquals(listOf("2 Avocados", "Brot"), list(id).items.map { it.note })
            shopping.restore(removed)
            assertTrue(list(id).items.single { it.note == "Zitrone" }.checked)
        }

    @Test
    fun `items dragged into a new order take the places they held, and the others keep theirs`() =
        runBlocking {
            val id = listWith("Brot", "2 Avocados", "300 ml Milch", "Zitrone")
            val bread = idOf(id, "Brot")
            val avocados = idOf(id, "2 Avocados")
            val milk = idOf(id, "300 ml Milch")

            shopping.reorder(id, listOf(milk, bread, avocados))

            val places = list(id).items.associate { it.note to it.position }
            assertEquals(mapOf("300 ml Milch" to 0, "Brot" to 1, "2 Avocados" to 2, "Zitrone" to 3), places)
        }

    @Test
    fun `the aisles take the shop's order, and lists made later start in it`() =
        runBlocking {
            val id = shopping.createList("Wocheneinkauf")
            val aisles = list(id).aisles
            val baking = aisles.single { it.name == "Backen und Gewürze" }

            shopping.orderAisles(id, listOf(baking.id))

            assertEquals(listOf("Backen und Gewürze", "Obst und Gemüse", "Milchprodukte und Eier"), list(id).aisles.map { it.name })
            assertEquals(list(id).aisles, list(shopping.createList("Party")).aisles)
        }

    @Test
    fun `a thing filed under an aisle goes there again when it is added anew, whatever its amount`() =
        runBlocking {
            val id = listWith("2 Avocados")
            val produce = list(id).aisles.single { it.name == "Obst und Gemüse" }

            shopping.editItem(id, idOf(id, "2 Avocados"), text = null, aisle = produce)
            assertEquals(produce, list(id).items.single().aisle)
            assertEquals("its text stays", "2 Avocados", list(id).items.single().note)

            shopping.add(id, "3 avocados")
            shopping.add(id, "Zahnpasta")
            assertEquals(produce, list(id).items.single { it.note == "3 avocados" }.aisle)
            assertNull("what was never filed stays without an aisle", list(id).items.single { it.note == "Zahnpasta" }.aisle)
        }

    @Test
    fun `new text replaces an item's amount and food, and the aisle it was given stays`() =
        runBlocking {
            val id = shopping.createList("Wocheneinkauf")
            shopping.addRecipe(id, sampleRecipe(ingredients = listOf(milk(300.0))), scale = 1.0)
            val dairy = list(id).aisles.single { it.name == "Milchprodukte und Eier" }
            val item = list(id).items.single()

            shopping.editItem(id, item.id, text = "1 l Hafermilch", aisle = dairy)

            val edited = list(id).items.single()
            assertEquals("1 l Hafermilch", edited.note)
            assertNull(edited.food)
            assertEquals(0.0, edited.quantity, 0.0)
            assertEquals(dairy, edited.aisle)
        }

    @Test
    fun `a recipe's ingredients join what the list has open already, amounts added up, and name the recipe`() =
        runBlocking {
            val id = listWith("2 Eier")
            val pancakes = sampleRecipe("Pfannkuchen", ingredients = listOf(milk(250.0), line("3 Eier"), line("Für die Füllung:")))
            val porridge = sampleRecipe("Porridge", ingredients = listOf(milk(200.0)))

            shopping.addRecipe(id, pancakes, scale = 2.0)
            shopping.addRecipe(id, porridge, scale = 1.0)

            val items = list(id).items
            assertEquals("a heading is no ingredient", 2, items.size)
            assertEquals("8 Eier", items.single { it.food == null }.note)
            val milk = items.single { it.food != null }
            assertEquals(700.0, milk.quantity, 0.0)
            assertEquals(listOf("Pfannkuchen", "Porridge"), milk.recipeNames.sorted())
            assertEquals("the milk goes into the aisle its food is found in", "Milchprodukte und Eier", milk.aisle?.name)
        }

    @Test
    fun `an aisle is made once, renamed into another it merges with that one, and deleted its items stay`() =
        runBlocking {
            val id = listWith("Salz")
            val spices = shopping.createAisle("Gewürze")
            assertEquals(spices, shopping.createAisle(" gewürze "))
            assertEquals(spices, list(id).aisles.last())
            shopping.editItem(id, idOf(id, "Salz"), text = null, aisle = spices)

            shopping.renameAisle(spices.id, "Backen und Gewürze")
            val baking = list(id).aisles.single { it.name == "Backen und Gewürze" }
            assertEquals(baking, list(id).items.single().aisle)
            assertEquals(LocalData.AISLES.size, list(id).aisles.size)

            shopping.deleteAisle(baking.id)
            assertNull(list(id).items.single().aisle)
            assertTrue(list(id).aisles.none { it.id == baking.id })
        }

    private fun milk(ml: Double) =
        Ingredient(
            id = "milk-$ml",
            quantity = ml,
            unit = IngredientUnit("Milliliter", abbreviation = "ml", useAbbreviation = true),
            food = IngredientFood("Milch", aisle = "Milchprodukte und Eier"),
        )

    private fun line(text: String) = Ingredient(id = text, note = text)
}
