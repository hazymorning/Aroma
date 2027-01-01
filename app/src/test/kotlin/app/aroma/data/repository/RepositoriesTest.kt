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
import app.aroma.core.model.Step
import app.aroma.data.local.AisleMemoryEntity
import app.aroma.data.settings.adding
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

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
    fun `the same amount in brackets adds up with the first`() =
        runBlocking {
            val milk = Recipe(id = "milk", name = "Milchreis", ingredients = listOf(Ingredient("milk", note = "1 cup (240 ml) milk")))
            val list = data.shopping.createList("Samstag")

            data.shopping.addRecipe(list, milk, scale = 1.0)
            data.shopping.addRecipe(list, milk, scale = 2.0)

            assertEquals(listOf("3 cup (720 ml) milk"), checkNotNull(data.shopping.list(list).first()).items.map { it.note })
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
    fun `a cookbook counts what it holds and shows the photos of its newest recipes that have one`() =
        runBlocking {
            data.cookbooks.create("Winter", "", FilingChoice())
            val organizers = data.organizers.organizers().first()
            for ((name, photo) in listOf("Suppe" to Photo("soup"), "Eintopf" to Photo("stew"), "Brot" to null)) {
                data.recipes.add(Recipe(id = "", name = name, tags = organizers.tags, photo = photo))
            }
            data.recipes.add(Recipe(id = "", name = "Salat", photo = Photo("salad")))

            val covers = data.cookbooks.covers().first()
            val cover = covers.single()
            assertEquals(3 to listOf(Photo("stew"), Photo("soup")), cover.recipeCount to cover.photos)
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
    fun `a search quotes the line of a recipe whose name leaves out the words`() =
        runBlocking {
            val steps =
                listOf(
                    "Eier, Milch und **Butter** verquirlen.",
                    "Den Teig zehn Minuten ruhen lassen und auf einem gefetteten Blech im Ofen backen.",
                )
            val pancakes =
                Recipe(
                    id = "pancakes",
                    name = "Fluffige Pancakes",
                    ingredients = listOf(Ingredient("butter", note = "30 g Butter, weich")),
                    steps = steps.map { Step(id = it, text = it) },
                )
            data.recipes.add(pancakes, "pancakes")

            suspend fun line(search: String) = data.recipes.foundLines(listOf("pancakes"), search)["pancakes"]

            suspend fun quoted(search: String) = line(search)?.let { found -> found.words.map { found.text.substring(it) } to found.text }

            assertNull(line("pancake"))
            assertEquals(listOf("Butter") to "30 g Butter, weich", quoted("Pancakes butt"))
            assertEquals(listOf("Milch", "Butter") to "Eier, Milch und Butter verquirlen.", quoted("butter milch"))
            assertEquals(listOf("Blech") to "… auf einem gefetteten Blech im Ofen backen.", quoted("blech"))
        }

    @Test
    fun `a quoted line has no Markdown, and an umlaut made of two signs is found all the same`() =
        runBlocking {
            val steps =
                listOf(
                    "### Teig vorbereiten",
                    "- [Pizzaboden](https://example.org/boden) ausrollen",
                    "Ka\u0308se daru\u0308berstreuen",
                )
            val pizza = Recipe(id = "pizza", name = "Pizza", steps = steps.map { Step(id = it, text = it) })
            data.recipes.add(pizza, "pizza")

            suspend fun quoted(search: String) = data.recipes.foundLines(listOf("pizza"), search)["pizza"]?.text

            assertEquals("Teig vorbereiten", quoted("teig"))
            assertEquals("• Pizzaboden ausrollen", quoted("pizzaboden"))
            assertEquals("Ka\u0308se daru\u0308berstreuen", quoted("käse"))
            assertNull(quoted("!!!"))
        }

    @Test
    fun `it is never the first time if an earlier one is known`() =
        runBlocking {
            data.recipes.add(Recipe(id = "soup", name = "Suppe"), "soup")
            data.recipes.add(Recipe(id = "stew", name = "Eintopf", lastCooked = Instant.parse("2026-11-20T18:00:00Z")), "stew")

            assertEquals(listOf(1, 2), List(2) { data.recipes.cooked("soup") })
            assertEquals(0, data.recipes.cooked("stew"))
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

    @Test
    fun `an aisle that an older version remembered together with the unit is found, and can be taken back`() =
        runBlocking {
            val id = data.shopping.createList("Samstag")

            suspend fun list() = checkNotNull(data.shopping.list(id).first())

            suspend fun added(): ShoppingItem {
                data.shopping.add(id, listOf("1 Kugel Mozzarella"))
                return list().items.last()
            }
            val aisle = list().aisles.first()
            data.database.shopping().remember(AisleMemoryEntity("kugel mozzarella", aisle.id))

            val cheese = added()
            assertEquals(aisle, cheese.aisle)

            data.shopping.editItem(id, cheese.id, text = null, aisle = null)
            assertNull(added().aisle)
        }

    @Test
    fun `a recipe counts as bought for a week after the last of it is checked off`() =
        runBlocking {
            val week = listOf("Linsen", "Reis").map { Recipe(it, it, ingredients = listOf(Ingredient(it, note = it))) }
            week.forEach { data.recipes.add(it, it.id) }
            val list = data.shopping.createList("Samstag")

            suspend fun onLists(at: Instant) =
                ShoppingRepository(data.database, { "" }, { emptyList() }, Clock.fixed(at, ZoneOffset.UTC))
                    .recipesOnLists(LocalDate.of(2026, 11, 23))
                    .first()
                    .keys

            data.shopping.addRecipes(list, week)
            val lentils = checkNotNull(data.shopping.list(list).first()).items.first { it.note == "Linsen" }
            data.shopping.setChecked(list, listOf(lentils.id), checked = true)

            val bought = data.clock.instant()
            assertEquals(setOf("Linsen", "Reis"), onLists(bought + Duration.ofDays(6)))
            assertEquals(setOf("Reis"), onLists(bought + Duration.ofDays(8)))
        }

    @Test
    fun `what was bought for a dish does not count for a later week, but what is still open does`() =
        runBlocking {
            val monday = LocalDate.of(2026, 11, 23)
            val soup = Recipe("soup", "Suppe", ingredients = listOf(Ingredient("lentils", note = "Linsen")))
            data.recipes.add(soup, "soup")
            data.mealPlans.add(monday.plusDays(2), Meal.Dinner, "soup")
            val list = data.shopping.createList("Samstag")
            data.shopping.addRecipes(list, listOf(soup))

            suspend fun onLists(week: LocalDate) = data.shopping.recipesOnLists(week).first()
            assertEquals(mapOf("soup" to list), onLists(monday.plusWeeks(1)))

            val lentils = checkNotNull(data.shopping.list(list).first()).items.single()
            data.shopping.setChecked(list, listOf(lentils.id), checked = true)
            assertEquals(mapOf("soup" to list), onLists(monday))
            assertEquals(emptyMap<String, String>(), onLists(monday.plusWeeks(1)))
        }

    @Test
    fun `only recipes with ingredients are counted`() =
        runBlocking {
            data.recipes.add(Recipe("soup", "Suppe", ingredients = listOf("Linsen", "Salz").map { Ingredient(it, note = it) }), "soup")
            data.recipes.add(Recipe("bread", "Brot"), "bread")

            assertEquals(mapOf("soup" to 2), data.recipes.ingredientCounts(listOf("soup", "bread", "gone")).first())
        }

    private suspend fun rule(book: String) = checkNotNull(data.cookbooks.get(book)).rule as CookbookRule.Filed
}
