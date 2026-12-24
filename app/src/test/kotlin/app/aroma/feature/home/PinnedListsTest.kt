package app.aroma.feature.home

import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PinnedListsTest {
    private val local = LocalData()
    private val recipes = local.recipes

    @After
    fun tearDown() = local.close()

    @Test
    fun `lists show and count only the recipes still here`() =
        runBlocking {
            val soup = recipes.add(Recipe(id = "", name = "Soup"))
            val salad = recipes.add(Recipe(id = "", name = "Salad"))
            val cake = recipes.add(Recipe(id = "", name = "Cake"))
            val treats = HomeBlock("treats", HomeKind.Pinned, title = "Treats", arranged = listOf(cake, soup))
            val empty = HomeBlock("empty", HomeKind.Pinned, title = "Empty")
            val saved = HomeBlock("saved", HomeKind.Saved)

            val shown = recipes.recipes(RecipeQuery(ids = treats.arranged)).first()
            assertEquals(setOf("Cake", "Soup"), shown.map { it.name }.toSet())
            assertEquals(emptyList<String>(), recipes.recipes(RecipeQuery(ids = emptyList())).first())

            recipes.delete(soup)
            val lists = recipes.pinnedLists(flowOf(listOf(treats, saved, empty))).first()
            assertEquals(listOf(PinnedList(treats, 1), PinnedList(empty, 0)), lists)
            assertEquals(setOf(cake, salad), recipes.existing(setOf(soup, salad, cake)).first())
        }
}
