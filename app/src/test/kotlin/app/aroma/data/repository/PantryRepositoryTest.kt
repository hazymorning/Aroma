package app.aroma.data.repository

import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Recipe
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the pantry reads of the recipes, to find the ones that go with what is at hand. */
@RunWith(RobolectricTestRunner::class)
class PantryRepositoryTest {
    private val data = LocalData()
    private val pantry = data.pantry

    @After
    fun tearDown() = data.close()

    private suspend fun add(name: String, vararg lines: String) =
        data.recipes.add(Recipe(id = "", name = name, ingredients = IngredientLines.read(lines.toList())))

    private fun PantryIndex.labels(name: String) = recipes.single { it.summary.name == name }.needs.map { it.label }

    @Test
    fun `the index reads every recipe once, and again what changed`() =
        runBlocking {
            add("Frittata", "4 Eier", "1 Zucchini", "100 g Feta")
            val fritters = add("Puffer", "2 Zucchini", "1 Ei", "3 EL Mehl")
            assertEquals(2 to 0, pantry.index.first().let { it.total to it.read })

            pantry.fill()
            val first = pantry.index.first()
            assertEquals(2 to 2, first.total to first.read)
            assertEquals(listOf("Eier", "Zucchini", "Feta"), first.labels("Frittata"))

            val puffer = checkNotNull(data.recipes.get(fritters))
            data.recipes.update(puffer.copy(ingredients = IngredientLines.read(listOf("2 Zucchini", "1 Ei", "100 g Feta"))))
            assertEquals("the changed one waits to be read again", 1, pantry.index.first().read)

            pantry.fill()
            val changed = pantry.index.first()
            assertEquals(2, changed.read)
            assertEquals(listOf("Zucchini", "Ei", "Feta"), changed.labels("Puffer"))
        }
}
