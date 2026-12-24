package app.aroma.data.repository

import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.Organizers
import app.aroma.core.model.Photo
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.ShoppingItem
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RepositoriesTest {
    private val data = LocalData()

    @After
    fun close() = data.close()

    @Test
    fun `amounts in the same unit add up, also where the food is not known`() =
        runBlocking {
            val tomatoes = Ingredient("tomatoes", quantity = 2.0, unit = IngredientUnit("Dose"), note = "Tomaten")
            val sauce = Recipe(id = "sauce", name = "Soße", ingredients = listOf(tomatoes))
            val list = data.shopping.createList("Samstag")

            data.shopping.addRecipes(list, listOf(sauce, sauce))

            val item = checkNotNull(data.shopping.list(list).first()).items.single()
            assertEquals(4.0, item.quantity, 0.0)
        }

    @Test
    fun `headings and lines without words never get on a list, even if they are chosen`() =
        runBlocking {
            val lines = listOf("200 g Linsen", "Für die Einlage:", "🥕", "2 Würstchen")
            val soup = Recipe(id = "soup", name = "Suppe", ingredients = lines.map { Ingredient(id = it, note = it) })
            val list = data.shopping.createList("Samstag")

            data.shopping.addRecipe(list, soup, scale = 1.0, chosen = lines.indices.toSet())

            val items = checkNotNull(data.shopping.list(list).first()).items
            assertEquals(listOf("200 g Linsen", "2 Würstchen"), items.map { it.note })
        }

    @Test
    fun `if a recipe of the week can't be added to a list, none of them is`() =
        runBlocking {
            val week = listOf("200 g Linsen", "300 g Reis").map { Recipe(it, it, ingredients = listOf(Ingredient(it, note = it))) }
            val list = data.shopping.createList("Samstag")
            data.database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER refuse BEFORE INSERT ON shopping_item WHEN NEW.note LIKE '%Reis' BEGIN SELECT RAISE(ABORT, ''); END",
            )

            val added = runCatching { data.shopping.addRecipes(list, week) }

            assertTrue(added.isFailure)
            assertEquals(emptyList<ShoppingItem>(), checkNotNull(data.shopping.list(list).first()).items)
        }

    @Test
    fun `a cookbook whose tag was deleted can be filled again once it is saved`() =
        runBlocking {
            val soup = data.recipes.add(Recipe(id = "", name = "Suppe"))
            val book = data.cookbooks.create("Winter", "", FilingChoice())
            val choice = checkNotNull(FilingChoice.of(rule(book)))
            data.organizers.delete(choice.tagIds.single())

            data.cookbooks.update(book, "Winter", "", choice)

            val filed = rule(book).adding(Organizers(), data.organizers.organizers().first())
            data.recipes.file(soup, checkNotNull(filed))
            assertEquals(listOf("Suppe"), data.recipes.read(RecipeQuery(cookbook = book)).map { it.name })
        }

    @Test
    fun `a cookbook counts what it holds and shows the photo of the newest recipe that has one`() =
        runBlocking {
            data.cookbooks.create("Winter", "", FilingChoice())
            val organizers = data.organizers.organizers().first()
            for ((name, photo) in listOf("Suppe" to Photo("soup"), "Eintopf" to Photo("stew"), "Brot" to null)) {
                data.recipes.add(Recipe(id = "", name = name, tags = organizers.tags, photo = photo))
            }
            data.recipes.add(Recipe(id = "", name = "Salat", photo = Photo("salad")))

            val covers = data.cookbooks.covers().first()
            val cover = covers.single()
            assertEquals(3 to Photo("stew"), cover.recipeCount to cover.photo)
        }

    @Test
    fun `a dish put back into the plan stands where it stood`() =
        runBlocking {
            val day = LocalDate.of(2026, 11, 23)
            val dishes = listOf("Suppe", "Salat", "Brot")
            dishes.forEach { data.mealPlans.add(day, Meal.Dinner, null, title = it) }
            val salad = data.mealPlans.read(day, 1)[1]

            data.mealPlans.delete(salad.id)
            data.mealPlans.restore(salad)

            assertEquals(dishes, data.mealPlans.read(day, 1).map { it.title })
        }

    @Test
    fun `a recipe is found once by its new name and tag and no more by the old ones`() =
        runBlocking {
            val id = data.recipes.add(Recipe(id = "", name = "Suppe", tags = listOf(Organizer.new("Winter"))))
            val recipe = checkNotNull(data.recipes.get(id))
            data.recipes.update(recipe.copy(name = "Eintopf"))
            data.organizers.rename(recipe.tags.single().id, "Herbst")

            suspend fun found(text: String) = data.recipes.read(RecipeQuery(search = text)).size
            assertEquals(listOf(1, 1, 0, 0), listOf("Eintopf", "Herbst", "Suppe", "Winter").map { found(it) })
        }

    @Test
    fun `aisles keep the order given to them while one of them is deleted`() =
        runBlocking {
            val list = data.shopping.createList("Samstag")
            val aisles = checkNotNull(data.shopping.list(list).first()).aisles
            data.shopping.deleteAisle(aisles[1].id)

            data.shopping.orderAisles(list, aisles.reversed().map { it.id })

            assertEquals(listOf(aisles[2], aisles[0]), checkNotNull(data.shopping.list(list).first()).aisles)
        }

    private suspend fun rule(book: String) = checkNotNull(data.cookbooks.get(book)).rule as CookbookRule.Filed
}
