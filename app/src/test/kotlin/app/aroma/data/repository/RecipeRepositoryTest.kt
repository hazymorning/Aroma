package app.aroma.data.repository

import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.RecipeSort
import app.aroma.testing.LocalData
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** Recipe lists in every order and length, and what a deleted recipe leaves behind. */
@RunWith(RobolectricTestRunner::class)
class RecipeRepositoryTest {
    private val data = LocalData()
    private val recipes = data.recipes

    @After
    fun tearDown() = data.close()

    @Test
    fun `a short list is the start of the whole one, in every order`() =
        runBlocking {
            repeat(RECIPES) {
                val rating = if (it % 4 == 0) null else (it % 5 + 1).toDouble()
                val cooked = if (it % 3 == 0) null else Instant.ofEpochSecond(it % 4L)
                recipes.add(Recipe(id = "", name = "Rezept $it", rating = rating, lastCooked = cooked))
            }

            RecipeSort.entries.forEach { sort ->
                val query = RecipeQuery(sort = sort, seed = "Montag")
                assertEquals(sort.name, recipes.read(query).take(LIMIT), recipes.read(query, LIMIT))
            }
        }

    @Test
    fun `a deleted recipe leaves nothing in the search`() =
        runBlocking {
            val soup = recipes.add(Recipe(id = "", name = "Linsensuppe"))

            recipes.delete(soup)

            val left = data.database.query("SELECT recipeId FROM recipe_search WHERE recipeId = ?", arrayOf(soup)).use { it.count }
            assertEquals(0, left)
        }

    private companion object {
        const val RECIPES = 30
        const val LIMIT = 12
    }
}
