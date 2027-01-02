package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Color
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.format.IngredientLines
import app.aroma.core.model.Aisle
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.IngredientUnit
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Organizers
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.Step
import app.aroma.data.local.MealPlanEntity
import app.aroma.data.local.MealieKind
import app.aroma.data.local.RecipeLinkState
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncProgress
import app.aroma.testing.FakeMealie
import app.aroma.testing.LocalData
import app.aroma.testing.jpeg
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

class MealieSyncTest(private val version: FakeMealie.Version) : MealieTest(version) {
    @Test
    fun `the first connection joins both sides and makes nothing twice`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            mealie.addRecipe(
                "Linsensuppe",
                "orgURL" to "https://example.com/linsen",
                "description" to "Aus Mealie",
                "recipeCategory" to mealie.filed("categories", soups),
            )
            mealie.addRecipe("Brot")
            mealie.addLabel("Kühlregal")
            mealie.addList("Wocheneinkauf", "Milch")
            val phone = phone()
            phone.recipes.add(
                Recipe(
                    id = "",
                    name = "Rote Linsensuppe",
                    sourceUrl = "https://www.example.com/linsen/",
                    categories = listOf(Organizer.new("suppen")),
                ),
            )
            phone.recipes.add(Recipe(id = "", name = "Kuchen"))
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("Brot", "Milch"))
            val aisle = phone.aisles(list).last()
            phone.shopping.editItem(list, phone.items(list).last().id, text = null, aisle)

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(listOf("Brot", "Kuchen", "Rote Linsensuppe"), mealie.recipeNames.sorted())
            assertEquals(listOf("Brot", "Kuchen", "Rote Linsensuppe"), phone.names())
            assertEquals("Aus Mealie", phone.recipe("Rote Linsensuppe").description)
            assertEquals(listOf("Suppen"), mealie.organizerNames("categories"))
            assertEquals(listOf("Suppen"), phone.categories().map { it.name })
            assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
            assertEquals(listOf("Brot", "Milch"), mealie.itemsOf("Wocheneinkauf").sorted())
            assertEquals((LocalData.AISLES + "Kühlregal").sorted(), mealie.labelNames.sorted())
            assertEquals(aisle, phone.items(list).single { it.note == "Milch" }.aisle)
        }

    @Test
    fun `recipes of one name from different sources stay two at the first connection`() =
        runBlocking<Unit> {
            mealie.addRecipe("Pizza", "orgURL" to "https://example.com/pizza")
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Pizza", sourceUrl = "https://example.org/pizza"))

            phone.run()

            assertEquals(listOf("Pizza", "Pizza (1)"), phone.names())
            assertEquals(2, mealie.recipeNames.size)
        }

    @Test
    fun `download progress counts committed batches and clears when sync ends`() =
        runBlocking<Unit> {
            val ids = List(21) { mealie.addRecipe("Brot $it") }
            val phone = phone()
            var seen: SyncProgress? = null
            phone.runDuring("/api/recipes/${ids.last()}", "GET") { seen = phone.progress() }
            assertEquals(SyncProgress(20, 21), seen)
            assertNull(phone.progress())

            val other = phone()
            mealie.fail("/api/recipes/${ids.last()}", 503)
            assertEquals(MealieSync.Outcome.TryAgain, other.run())
            assertNull(other.progress())
        }

    @Test
    fun `two videos of one site and two different recipes of one name stay two at the first connection`() =
        runBlocking<Unit> {
            mealie.addRecipe("Tiramisu", "orgURL" to "https://example.com/watch?v=1", "recipeInstructions" to stepsInMealie("Rühren."))
            mealie.addRecipe(
                "Waffeln",
                "recipeInstructions" to stepsInMealie("Mit Wasser."),
                "recipeIngredient" to linesInMealie("Salz", "Mehl"),
            )
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Ramen", sourceUrl = "https://example.com/watch?v=2", steps = steps("Kochen.")))
            val lines = IngredientLines.read(listOf("Salz", "Milch", "Hefe"))
            phone.recipes.add(Recipe(id = "", name = "Waffeln", ingredients = lines, steps = steps("Mit Milch.")))

            repeat(2) { phone.run() }

            val both = mapOf("Ramen" to "Kochen.", "Tiramisu" to "Rühren.", "Waffeln" to "Mit Wasser.", "Waffeln (1)" to "Mit Milch.")
            assertEquals(
                both,
                phone.names().associateWith {
                    phone
                        .recipe(it)
                        .steps
                        .single()
                        .text
                },
            )
            assertEquals(both, mealie.recipeNames.sorted().associateWith { mealie.stepsOf(phone.mealieId(phone.recipe(it).id)).single() })
        }

    @Test
    fun `changes on both sides come over, and a conflict keeps the other version beside`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Linsensuppe", steps = steps("Kochen.")))
            phone.run()
            val mealieId = phone.mealieId(id)

            mealie.change(mealieId, "description" to "Aus Mealie")
            phone.change(id) { it.copy(notes = listOf(RecipeNote("", "Vom Handy"))) }
            phone.run(full = false)
            assertEquals("Aus Mealie", phone.recipe("Linsensuppe").description)
            assertEquals(listOf("Vom Handy"), mealie.recipe(mealieId)["notes"].objects().map { it.text("text") })

            phone.change(id) { it.copy(steps = steps("In Wasser kochen.")) }
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            mealie.change(mealieId, "recipeInstructions" to stepsInMealie("In Brühe kochen."))
            phone.run(full = false)
            assertEquals(listOf("In Brühe kochen."), phone.recipe("Linsensuppe").steps.map { it.text })
            assertEquals(listOf("In Wasser kochen."), phone.otherVersion("Linsensuppe").steps.map { it.text })
            phone.run(full = false)
            assertTrue("the version kept beside goes to Mealie too", phone.otherVersion("Linsensuppe").name in mealie.recipeNames)
        }

    @Test
    fun `a step and a note from the phone leave Mealie the units and foods of ingredients and the ids of other notes`() =
        runBlocking<Unit> {
            val flour = """{"quantity": 2, "unit": {"id": "kg", "name": "kg"}, "food": {"id": "mehl", "name": "Mehl"}}""".json()
            val tip = """{"title": "", "text": "Mit Körnern.", "referenceId": "${UUID.randomUUID()}"}""".json()
            val id = mealie.addRecipe("Brot", "recipeIngredient" to JsonArray(listOf(flour)), "notes" to JsonArray(listOf(tip)))
            val phone = phone()
            phone.run()
            phone.change(phone.recipe("Brot").id) { it.copy(steps = steps("Kneten."), notes = it.notes + RecipeNote("", "Vom Handy")) }

            phone.run(full = false)

            assertEquals(listOf("Kneten."), mealie.stepsOf(id))
            val line = mealie.recipe(id)["recipeIngredient"].objects().single()
            assertEquals(flour, line.filterKeys { it in flour })
            val notes = mealie.recipe(id)["notes"].objects()
            assertEquals(tip, notes.first())
            assertEquals(listOf("Mit Körnern.", "Vom Handy"), notes.map { it.text("text") })
        }

    @Test
    fun `foods put together or deleted in Mealie take no words from a recipe that the phone changes later`() =
        runBlocking<Unit> {
            fun line(food: String, id: String) = """{$id "quantity": 2, "unit": {"id": "kg", "name": "kg"}, "food": ${food(food)}}""".json()
            val withId = listOf("Zwiebel", "Mehl").map { line(it, """"referenceId": "${UUID.randomUUID()}",""") }
            val withoutId = listOf("Butter", "Salz").map { line(it, "") }
            val id = mealie.addRecipe("Suppe", "recipeIngredient" to JsonArray(withId + withoutId))
            val phone = phone()
            phone.run()
            mealie.replaceFood("Zwiebel", food("Zwiebeln"))
            mealie.replaceFood("Mehl", null)
            mealie.replaceFood("Butter", food("Margarine"))
            phone.change(phone.recipe("Suppe").id) { it.copy(steps = steps("Lange kochen.")) }

            phone.run(full = false)

            val shown = listOf("2 kg Zwiebeln", "2 kg Mehl", "2 kg Butter", "2 kg Salz")
            assertEquals(shown, phone.recipe("Suppe").ingredients.map(IngredientLines::line))
            assertEquals(listOf(null, "2 kg Mehl", "2 kg Butter", null), mealie.linesOf(id))
            val lines = mealie.recipe(id)["recipeIngredient"].objects()
            assertEquals(listOf(food("Zwiebeln"), food("Salz")), listOf(lines.first(), lines.last()).map { it["food"] })
        }

    @Test
    fun `a recipe used as an ingredient in Mealie has its name on the phone, also where 1_6 stored only the amount or it is deleted`() =
        runBlocking<Unit> {
            val dough = mealie.addRecipe("Pizzateig")
            val line = """{"quantity": 1.5, "note": "", "display": "1 ¹/₂", "referencedRecipe": {"id": "$dough", "name": "Pizzateig"}}"""
            val mealieId = mealie.addRecipe("Pizza", "recipeIngredient" to JsonArray(listOf(line.json())))
            val phone = phone()
            phone.run()
            val pizza = phone.recipe("Pizza")
            assertEquals(listOf("1 ½ Pizzateig"), pizza.ingredients.map(IngredientLines::line))

            val before = pizza.copy(ingredients = pizza.ingredients.map { it.copy(food = null, note = "1 ¹/₂") })
            phone.recipes.write(before, pizza.updatedAt.toEpochMilli())
            phone.run(full = false)
            assertEquals(pizza, phone.recipe("Pizza"))
            val found = phone.recipes.read(RecipeQuery(search = "Pizzateig"))
            assertEquals(setOf("Pizza", "Pizzateig"), found.map { it.name }.toSet())

            mealie.removeRecipe(dough)
            phone.change(pizza.id) { it.copy(steps = steps("Backen.")) }
            phone.run(full = false)
            assertEquals(listOf("1 ½ Pizzateig"), mealie.linesOf(mealieId))
            assertEquals(listOf("1 ½ Pizzateig"), phone.recipe("Pizza").ingredients.map(IngredientLines::line))
        }

    @Test
    fun `a step changed in Mealie leaves amount, unit and food of the phone's ingredients`() =
        runBlocking<Unit> {
            val phone = phone()
            val flour = Ingredient("1", quantity = 2.0, unit = IngredientUnit("kg"), food = IngredientFood("Mehl"))
            val id = phone.recipes.add(Recipe(id = "", name = "Brot", ingredients = listOf(flour), steps = steps("Kneten.")))
            phone.run()

            suspend fun changeStepInMealie(text: String) {
                mealie.change(phone.mealieId(id), "recipeInstructions" to stepsInMealie(text))
                phone.run(full = false)
                val bread = phone.recipe("Brot")
                assertEquals(listOf(text), bread.steps.map { it.text })
                assertEquals(listOf(flour), bread.ingredients.map { it.copy(id = flour.id) })
            }

            changeStepInMealie("Lange kneten.")
            phone.change(id) { it.copy(description = "Auf dem Handy geändert") }
            changeStepInMealie("Kurz kneten.")
        }

    @Test
    fun `amounts of a recipe that 1_6 rounded for Mealie stay right on the phone, and go there again`() =
        runBlocking<Unit> {
            val phone = phone()
            val lines = listOf("0,4 l Wasser", "1.000 g Mehl", "2 Eier")
            val id = phone.recipes.add(Recipe(id = "", name = "Teig", ingredients = IngredientLines.read(lines), steps = steps("Kneten.")))
            phone.run()
            val mealieId = phone.mealieId(id)
            mealie.change(mealieId, "recipeIngredient" to linesInMealie("⅜ l Wasser", "1 g Mehl", "2 Eier"))
            val sent = mealie.recipe(mealieId)
            val link = phone.links.recipeLink(id)!!
            phone.links.upsertRecipeLink(link.copy(base = "$sent", serverVersion = sent.text("updatedAt")))

            mealie.change(mealieId, "recipeIngredient" to linesInMealie("⅜ l Wasser", "1 g Mehl", "3 Eier"))
            mealie.change(mealieId, "recipeInstructions" to stepsInMealie("Lange kneten."))
            phone.run()

            val here = phone.recipe("Teig")
            assertEquals(listOf("Lange kneten."), here.steps.map { it.text })
            assertEquals(listOf("0,4 l Wasser", "1.000 g Mehl", "3 Eier"), here.ingredients.map { it.note })
            assertEquals(listOf("0.4 l Wasser", "1000 g Mehl", "3 Eier"), mealie.linesOf(mealieId))
        }

    @Test
    fun `a 1 that Mealie 2_0 hides before an ingredient does not show on the phone, even where 1_6 stored it, but any other does`() =
        runBlocking<Unit> {
            val typed = listOf("""{"note": "200 g Linsen"}""", """{"quantity": 1.0, "note": "Lorbeerblatt"}""")
            val withFood = """{"quantity": 1.0, "food": ${food("Zwiebel")}}"""
            val lostItsFood = """{"quantity": 2.0, "note": "", "display": "2"}"""
            val lines = (typed + withFood + lostItsFood).map { it.json() }
            val mealieId = mealie.addRecipe("Suppe", "recipeIngredient" to JsonArray(lines))
            val leaf = if (version == FakeMealie.Version.V2) "Lorbeerblatt" else "1 Lorbeerblatt"
            val shown = listOf("200 g Linsen", leaf, "1 Zwiebel", "2")
            val inMealie = mealie.recipe(mealieId)
            val phone = phone()
            phone.run()
            val soup = phone.recipe("Suppe")
            assertEquals(shown, soup.ingredients.map(IngredientLines::line))

            val amounts = inMealie["recipeIngredient"].objects().map { it.text("quantity")?.toDouble() ?: 0.0 }
            val before = soup.copy(ingredients = soup.ingredients.zip(amounts) { line, amount -> line.copy(quantity = amount) })
            phone.change(soup.id) { before }
            phone.links.forgetAll()
            phone.run()
            assertEquals(shown, phone.recipe("Suppe").ingredients.map(IngredientLines::line))
            assertEquals(inMealie, mealie.recipe(mealieId))

            phone.change(soup.id) { before.copy(steps = steps("Kochen.")) }
            phone.recipes.rate(soup.id, 4)
            phone.run(full = false)
            assertEquals(shown, phone.recipe("Suppe").ingredients.map(IngredientLines::line))
            assertEquals(listOf("Kochen."), mealie.stepsOf(mealieId))
            assertEquals(listOf("200 g Linsen", "Lorbeerblatt", null, ""), mealie.linesOf(mealieId))

            phone.recipes.delete(soup.id)
            phone.run(full = false)
            assertTrue(phone.names().isEmpty())
            assertTrue(mealie.recipeNames.isEmpty())
        }

    @Test
    fun `amounts on a list that 1_6 rounded for Mealie stay right on the phone, with the recipes they are for`() =
        runBlocking<Unit> {
            val phone = phone()
            val flour = Ingredient("1", quantity = 312.5, unit = IngredientUnit("g"), food = IngredientFood("Mehl"))
            phone.recipes.add(Recipe(id = "", name = "Brot", ingredients = listOf(flour)))
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.addRecipe(list, phone.recipe("Brot"), scale = 1.0)
            phone.shopping.add(list, listOf("0,4 l Milch"))
            val items = phone.items(list)
            assertEquals(listOf(listOf("Brot"), emptyList()), items.map { it.recipeNames })
            phone.run()
            for ((item, rounded) in items.zip(listOf("313 g Mehl", "⅜ l Milch"))) {
                val link = phone.links.itemLinks(list).single { it.localId == item.id }
                mealie.changeItem(link.mealieId, "note" to rounded)
                val sent = mealie.items(mealie.listNamed("Wocheneinkauf")).single { it.id == link.mealieId }
                phone.links.upsertItemLink(link.copy(base = "$sent"))
            }

            phone.run()

            assertEquals(items, phone.items(list))
        }

    @Test
    fun `open items that read the same are added up, as Mealie puts them together`() =
        runBlocking<Unit> {
            val phone = phone()
            val onion = Ingredient("1", quantity = 1.0, food = IngredientFood("Zwiebel"))
            phone.recipes.add(Recipe(id = "", name = "Suppe", ingredients = listOf(onion)))
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("1 Zwiebel", "200 g Mehl", "1 l Saft", "2 l Saft"))
            phone.run()
            phone.shopping.addRecipe(list, phone.recipe("Suppe"), scale = 1.0)
            phone.shopping.add(list, listOf("200 g Mehl", "1 l Saft", "Milch", "Milch"))

            repeat(2) { phone.run() }

            assertEquals(listOf("2 Zwiebel", "400 g Mehl", "4 l Saft", "Milch"), mealie.itemsOf("Wocheneinkauf"))
            assertEquals(mealie.itemsOf("Wocheneinkauf"), phone.items(list).map { it.note })
            assertEquals(listOf("Suppe"), phone.items(list).first().recipeNames)
        }

    @Test
    fun `an item typed again while someone ticks or changes the first in Mealie stays open beside it`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("1 Zwiebel", "200 g Mehl"))
            phone.run()
            val (onion, flour) = mealie.items(mealie.listNamed("Wocheneinkauf")).map { it.id }
            mealie.changeItem(onion, "checked" to true)
            mealie.changeItem(flour, "note" to "1 kg Mehl")
            phone.shopping.add(list, listOf("1 Zwiebel", "200 g Mehl"))

            phone.run(full = false)

            val items = listOf("1 Zwiebel" to true, "1 kg Mehl" to false, "1 Zwiebel" to false, "200 g Mehl" to false)
            assertEquals(items.toSet(), phone.items(list).map { it.note to it.checked }.toSet())
            assertEquals(items.size, mealie.itemsOf("Wocheneinkauf").size)
        }

    @Test
    fun `an item ticked in Mealie is open again if the phone needs more of it, but not if it only moved`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("100 g Reis", "Milch"))
            phone.run()
            for (item in mealie.items(mealie.listNamed("Wocheneinkauf"))) mealie.changeItem(item.id, "checked" to true)
            val risotto = Recipe(id = "risotto", name = "Risotto", ingredients = IngredientLines.read(listOf("200 g Reis")))
            phone.shopping.addRecipe(list, risotto, scale = 1.0)
            phone.shopping.reorder(list, phone.items(list).map { it.id }.reversed())

            phone.run(full = false)

            assertEquals(
                mapOf("300 g Reis" to "false", "Milch" to "true"),
                mealie.items(mealie.listNamed("Wocheneinkauf")).associate { it.text("note") to it.text("checked") },
            )
            assertEquals(
                mapOf("300 g Reis" to false, "Milch" to true),
                phone.items(list).associate { IngredientLines.line(it) to it.checked },
            )
        }

    @Test
    fun `a recipe taken off an item in Mealie goes from it on the phone too, but a ticked item keeps its recipes`() =
        runBlocking<Unit> {
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Brot", ingredients = IngredientLines.read(listOf("500 g Mehl", "10 g Salz"))))
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.addRecipe(list, phone.recipe("Brot"), scale = 1.0)
            phone.run()
            val (flour, salt) = mealie.items(mealie.listNamed("Wocheneinkauf")).map { it.id }
            mealie.changeItem(flour, "recipeReferences" to JsonArray(emptyList()))
            // As Mealie 2.0 does with each ticked item.
            mealie.changeItem(salt, "recipeReferences" to JsonArray(emptyList()), "checked" to true)

            phone.run()

            assertEquals(listOf(emptyList(), listOf("Brot")), phone.items(list).sortedBy { it.checked }.map { it.recipeNames })
        }

    @Test
    fun `the 1 that Mealie has for an item typed in one piece does not get into its text`() =
        runBlocking<Unit> {
            val inMealie = mealie.addList("Wocheneinkauf", "200 g Mehl", "2 Zwiebeln")
            for (item in mealie.items(inMealie)) mealie.changeItem(item.id, "quantity" to 1)
            val phone = phone()
            phone.run()
            val (list) = phone.shopping.lists().first()

            val bread = Recipe(id = "brot", name = "Brot", ingredients = IngredientLines.read(listOf("300 g Mehl")))
            phone.shopping.addRecipe(list.id, bread, scale = 1.0)
            phone.shopping.add(list.id, listOf("2 Zwiebeln"))
            phone.run(full = false)

            assertEquals(listOf("500 g Mehl", "4 Zwiebeln"), mealie.items(inMealie).map { it.text("note") })
        }

    @Test
    fun `servings changed on the phone get to a Mealie that stores them only since an update`() =
        runBlocking<Unit> {
            val mealieId = mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            val id = phone.recipe("Brot").id
            val link = phone.links.recipeLink(id)!!
            phone.links.upsertRecipeLink(link.copy(base = "${JsonObject(link.base.json() - "recipeServings")}"))

            phone.change(id) { it.copy(servings = 6.0) }
            phone.run(full = false)

            val (field, servings) = if (version == FakeMealie.Version.V2) "recipeYield" to "6" else "recipeServings" to "6.0"
            assertEquals(servings, mealie.recipe(mealieId).text(field))
            assertEquals(6.0, phone.recipe("Brot").servings, 0.0)
        }

    @Test
    fun `a recipe renamed on the phone has its new name in Mealie too, with a number if that one is taken`() =
        runBlocking<Unit> {
            val bread = mealie.addRecipe("Brot")
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Sauerteig"))
            phone.run()
            phone.change(id) { it.copy(name = "Brot", description = "Vom Handy") }

            phone.run(full = false)

            val renamed = mealie.recipe(phone.mealieId(id))
            assertEquals("Brot (1)" to "Vom Handy", renamed.text("name") to renamed.text("description"))
            assertEquals(listOf("Brot", "Brot (1)"), phone.names())

            mealie.removeRecipe(bread)
            mealie.change(renamed.id, "description" to "Mit Sauerteig")
            phone.change(id) { it.copy(name = "Brot") }
            repeat(2) { phone.run() }
            assertEquals(listOf("Brot"), phone.names())
            assertEquals(listOf("Brot"), mealie.recipeNames)
        }

    @Test
    fun `a photo or a name that got to Mealie in a run that was cut short makes no second recipe`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot")
            val phone = phone()
            val (first, second) = listOf(Color.RED, Color.BLUE).map { phone.data.photos.save(jpeg(it)) }
            val id = phone.recipes.add(Recipe(id = "", name = "Sauerteig", photo = first, steps = steps("Kneten.")))
            phone.runCutShort("/api/recipes/sauerteig/image", "PUT")
            phone.run()
            val mealieId = phone.mealieId(id)
            val sent = mealie.recipe(mealieId)
            phone.change(id) { it.copy(photo = second) }
            phone.runCutShort("/api/recipes/sauerteig/image", "PUT")
            phone.change(id) { it.copy(photo = first) }
            phone.run()
            val here = phone.data.photos.load(first!!, PhotoSize.Full)!!
            assertArrayEquals(here.readBytes(), phone.api.recipePhoto(mealieId, ORIGINAL_PHOTO, null).bytes())
            phone.change(id) { it.copy(name = "Brot") }
            phone.runCutShort("/api/recipes/$mealieId", "PUT")

            repeat(2) { assertEquals(MealieSync.Outcome.Done, phone.run()) }

            assertEquals(listOf("Brot", "Brot (1)"), phone.names())
            assertEquals(listOf("Brot", "Brot (1)"), mealie.recipeNames.sorted())
            assertEquals(mealie.recipe(mealieId).text("image"), phone.links.recipeLink(id)!!.photoVersion)
        }

    @Test
    fun `a recipe that never reached Mealie is sent on the next run`() =
        runBlocking<Unit> {
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Brot"))
            mealie.loseRequest("POST", "/api/recipes")

            assertEquals(MealieSync.Outcome.TryAgain, phone.run())
            assertTrue(mealie.recipeNames.isEmpty())
            assertEquals(listOf("Brot"), phone.names())

            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(listOf("Brot"), phone.names())
        }

    @Test
    fun `what Mealie made or deleted without an answer is not made twice, and does not come back`() =
        runBlocking<Unit> {
            val old = mealie.addOrganizer("tags", "alt")
            val phone = phone()
            phone.run()
            val id = phone.recipes.add(Recipe(id = "", name = "Brot"))
            phone.recipes.cooked(id)
            phone.data.mealPlans.add(LocalDate.of(2026, 11, 24), Meal.Dinner, id)
            phone.data.organizers.create(OrganizerKind.Category, "Suppen")
            phone.data.cookbooks.create("Suppen", "", FilingChoice(phone.categories().map { it.id }))
            phone.shopping.add(phone.shopping.createList("Wocheneinkauf"), listOf("Milch"))
            phone.data.organizers.delete(phone.links.linkOf(MealieKind.Tag, old)!!.localId)
            val household = "/api/households"
            val made = listOf("/api/recipes", "/api/recipes/timeline/events", "$household/mealplans", "$household/cookbooks")
            val lost = (made + listOf("$household/shopping/lists", "$household/shopping/items")).map { "POST" to it }
            for ((method, path) in lost + ("DELETE" to "/api/organizers/tags/$old")) mealie.loseAnswer(method, path)

            repeat(lost.size + 1) { assertEquals(MealieSync.Outcome.TryAgain, phone.run()) }
            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertNull(phone.failure())
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(listOf("Brot"), phone.names())
            assertEquals(1, mealie.timeline.count { it.text("eventType") == "comment" })
            assertEquals(1, mealie.planned.size)
            assertEquals(listOf("Suppen"), mealie.cookbookNames)
            assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
            assertEquals(listOf("Milch"), mealie.itemsOf("Wocheneinkauf"))
            assertEquals(emptyList<String>(), mealie.organizerNames("tags"))
        }

    @Test
    fun `what got to Mealie without an answer can still be changed again, taken back or deleted on the phone`() =
        runBlocking<Unit> {
            val phone = phone()
            val (cake, soup, bread) = listOf("Kuchen", "Suppe", "Brot").map { phone.recipes.add(Recipe(id = "", name = it)) }
            val day = LocalDate.of(2026, 11, 24)
            val meals = phone.data.mealPlans
            meals.add(day, Meal.Dinner, cake)
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("Milch"))
            for (name in listOf("Eintöpfe", "Suppen")) phone.data.organizers.create(OrganizerKind.Category, name)
            val cookbooks = phone.data.cookbooks
            val cookbook = cookbooks.create("Suppen", "", FilingChoice(phone.categories().map { it.id }.take(1)))
            phone.run()

            phone.change(cake) { it.copy(description = "Zu süß") }
            phone.runCutShort("/api/recipes/${phone.mealieId(cake)}", "PATCH")
            phone.change(cake) { it.copy(description = "") }

            phone.change(soup) { it.copy(name = "Eintopf") }
            phone.runCutShort("/api/recipes/${phone.mealieId(soup)}", "PUT")
            phone.change(soup) { it.copy(name = "Linsensuppe") }

            phone.change(bread) { it.copy(description = "Zu trocken") }
            phone.runCutShort("/api/recipes/${phone.mealieId(bread)}", "PATCH")
            phone.recipes.delete(bread)

            val meal = meals.read(day, days = 1).single().id
            meals.move(meal, day.plusDays(1), Meal.Dinner)
            phone.runCutShort("/api/households/mealplans/${mealie.planned.single().id}", "PUT")
            meals.move(meal, day.plusDays(2), Meal.Dinner)

            cookbooks.update(cookbook, "Eintöpfe", "", FilingChoice(phone.categories().map { it.id }))
            phone.runCutShort("/api/households/cookbooks/${phone.links.link(MealieKind.Cookbook, cookbook)!!.mealieId}", "PUT")
            cookbooks.update(cookbook, "Suppen und Eintöpfe", "", null)

            val milk = phone.items(list).single().id
            phone.shopping.toggle(list, milk)
            val (milkLink) = phone.links.itemLinks(list)
            phone.runCutShort("$ITEMS/${milkLink.mealieId}", "PUT")
            mealie.changeItem(milkLink.mealieId, "note" to "2 l Milch")
            phone.shopping.toggle(list, milk)

            repeat(2) { assertEquals(MealieSync.Outcome.Done, phone.run()) }

            assertEquals(listOf("Kuchen", "Linsensuppe"), phone.names())
            assertEquals(phone.names(), mealie.recipeNames.sorted())
            assertEquals("", phone.recipe("Kuchen").description)
            assertEquals("", mealie.recipe(phone.mealieId(cake)).text("description"))
            assertEquals(listOf("${day.plusDays(2)}"), mealie.planned.map { it.text("date") })
            assertEquals(listOf("Suppen und Eintöpfe"), mealie.cookbookNames)
            assertEquals(listOf("Suppen und Eintöpfe"), phone.cookbooks().map { it.name })
            val milkThere = mealie.items(mealie.listNamed("Wocheneinkauf")).single()
            assertEquals(listOf("2 l Milch", "false"), listOf("note", "checked").map(milkThere::text))
            val milkHere = phone.items(list).single()
            assertEquals("2 l Milch" to false, milkHere.note to milkHere.checked)
        }

    @Test
    fun `a photo changed in Mealie comes to the phone, also past a proxy that keeps the one before`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            val phone = phone()
            val (before, after) =
                listOf(Color.RED, Color.BLUE).map { color ->
                    mealie.setPhoto(id, jpeg(color))
                    phone.run()
                    phone.data.photos
                        .load(phone.recipe("Brot").photo!!, PhotoSize.Full)!!
                        .readBytes()
                }
            assertFalse(before.contentEquals(after))
        }

    @Test
    fun `a photo that Mealie names but does not have takes none from the phone, and is not looked for again`() =
        runBlocking<Unit> {
            val bread = mealie.addRecipe("Brot", "image" to "lost")
            mealie.addRecipe("Kuchen", "image" to "lost")
            val phone = phone()
            val own = phone.data.photos.save(jpeg())
            phone.recipes.add(Recipe(id = "", name = "Brot", photo = own))

            phone.run()

            assertEquals(own, phone.recipe("Brot").photo)
            assertTrue(phone.api.recipePhoto(bread, "original.webp", null).contentLength() > 0)
            assertNull(phone.data.photos.load(phone.recipe("Kuchen").photo!!, PhotoSize.Small))
            assertNull(phone.recipe("Kuchen").photo)
        }

    @Test
    fun `the version that loses a conflict is kept, also where the run is cut short on the way`() =
        runBlocking<Unit> {
            val phone = phone()
            val mealieId = phone.addBreadChangedOnBothSides()
            mealie.fail(photo(mealieId), 503)

            assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
            mealie.recover(photo(mealieId))
            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals(listOf("In Mealie gebacken."), phone.otherVersion("Brot").steps.map { it.text })
            assertEquals(listOf("Auf dem Handy gebacken."), mealie.stepsOf(mealieId))
        }

    @Test
    fun `a run that loses Mealie while it loads the offline photos is tried again, and then they are all there`() =
        runBlocking<Unit> {
            val ids = listOf("Brot", "Kuchen").map { mealie.addRecipe(it) }
            ids.forEach { mealie.setPhoto(it, jpeg()) }
            val phone = phone()
            phone.run()
            phone.sync.setPhotosOffline(true)
            val away = ids.map(::photo) + "/api/app/about"
            away.forEach { mealie.fail(it, 503) }

            assertEquals(MealieSync.Outcome.TryAgain, phone.run())
            assertEquals(SyncFailure.Unreachable, phone.failure())
            away.forEach { mealie.recover(it) }
            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertNull(phone.failure())
            val photos = phone.names().map { phone.recipe(it).photo!! }
            assertTrue(photos.all { phone.data.photos.has(it, PhotoSize.Full) })
        }

    @Test
    fun `a conflict ends although Mealie has lost the photo of the recipe`() =
        runBlocking<Unit> {
            val phone = phone()
            val mealieId = phone.addBreadChangedOnBothSides()
            mealie.fail(photo(mealieId), 404)

            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertNull(phone.otherVersion("Brot").photo)
            assertEquals(listOf("Auf dem Handy gebacken."), mealie.stepsOf(mealieId))
        }

    @Test
    fun `a recipe changed in Mealie after a run has begun is not lost when the phone sends its own change`() =
        runBlocking<Unit> {
            val phone = phone()
            val (bread, cake) = listOf("Brot", "Kuchen").map { mealie.addRecipe(it) }
            phone.run()
            phone.change(phone.recipe("Brot").id) { it.copy(steps = steps("Auf dem Handy gebacken.")) }
            mealie.change(cake, "description" to "Mit Äpfeln")

            phone.runDuring("/api/recipes/$cake") {
                mealie.change(bread, "recipeInstructions" to stepsInMealie("In Mealie gebacken."))
            }

            val steps = listOf(phone.recipe("Brot"), phone.otherVersion("Brot")).map { it.steps.single().text }
            assertEquals(listOf("Auf dem Handy gebacken.", "In Mealie gebacken."), steps.sorted())
        }

    @Test
    fun `what the cook changes while a conflict is being solved is kept as well`() =
        runBlocking<Unit> {
            val phone = phone()
            val mealieId = phone.addBreadChangedOnBothSides()
            mealie.change(mealieId, "orgURL" to "https://example.com/brot")
            val id = phone.recipe("Brot").id

            phone.runDuring(photo(mealieId)) {
                phone.change(id) { it.copy(description = "Mit Sauerteig") }
                phone.recipes.rate(id, 5)
            }

            assertEquals(listOf("In Mealie gebacken."), phone.otherVersion("Brot").steps.map { it.text })
            assertEquals(listOf("Auf dem Handy gebacken."), mealie.stepsOf(mealieId))
            assertEquals("Mit Sauerteig", mealie.recipe(mealieId).text("description"))
            assertEquals("https://example.com/brot", phone.recipe("Brot").sourceUrl)
            assertEquals(5.0, phone.recipe("Brot").rating)
        }

    @Test
    fun `a rating given on the phone and a favorite chosen in Mealie are on both sides`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            mealie.rate(id, rating = null, favorite = true)
            phone.recipes.rate(phone.recipe("Brot").id, 4)

            phone.run(full = false)

            assertEquals(4.0 to true, phone.recipe("Brot").let { it.rating to it.isFavorite })
            val ratings = phone.api.ratings().ratings
            assertEquals(listOf(4.0 to true), ratings.map { it.rating to it.isFavorite })
        }

    @Test
    fun `a photo taken away on the phone goes from Mealie too, unless its version can't delete one`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            mealie.setPhoto(id, jpeg())
            val phone = phone()
            phone.run()
            phone.change(phone.recipe("Brot").id) { it.copy(photo = null) }
            mealie.fail("/api/recipes/brot/image", 502)
            assertEquals(MealieSync.Outcome.TryAgain, phone.run())
            mealie.recover("/api/recipes/brot/image")

            repeat(2) {
                assertEquals(MealieSync.Outcome.Done, phone.run())
                assertNull(phone.failure())
            }

            assertNull(phone.recipe("Brot").photo)
            assertEquals(version == FakeMealie.Version.V2, mealie.recipe(id).text("image") != null)
        }

    @Test
    fun `a recipe gone from Mealie goes from the phone only after a whole listing`() =
        runBlocking<Unit> {
            val phone = phone()
            mealie.addRecipe("Brot")
            val gone = mealie.addRecipe("Kuchen")
            phone.run()

            mealie.removeRecipe(gone)
            phone.run(full = false)
            assertEquals(listOf("Brot", "Kuchen"), phone.names())
            phone.run(full = true)
            assertEquals(listOf("Brot"), phone.names())
        }

    @Test
    fun `a recipe deleted in Mealie stays if it changed on the phone since, and goes there again with its times cooked and meals`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val there = mealie.addRecipe("Brot")
            mealie.plan("$day", "dinner", there, id = 7)
            val phone = phone()
            phone.run()
            val id = phone.recipe("Brot").id
            phone.recipes.cooked(id)
            phone.run()
            mealie.removeRecipe(there)
            phone.change(id) { it.copy(description = "Mit Nüssen") }

            phone.run()

            assertEquals("Mit Nüssen", phone.recipe("Brot").description)
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(1, phone.timesCooked(id))
            assertEquals(1, mealie.timeline.size)
            assertEquals(
                listOf(id),
                phone.data.mealPlans
                    .read(day, days = 1)
                    .map { it.recipe?.id },
            )
            assertEquals(listOf(phone.mealieId(id)), mealie.planned.map { it.text("recipeId") })
        }

    @Test
    fun `a recipe Mealie's list leaves out stays on the phone as long as Mealie has it`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            mealie.unlisted += id

            phone.run()

            assertEquals(listOf("Brot"), phone.names())
        }

    @Test
    fun `a recipe deleted on the phone and changed in Mealie comes back with when it was cooked and planned`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val id = mealie.addRecipe("Brot")
            mealie.plan("$day", "dinner", id, id = 7)
            val phone = phone()
            phone.run()
            phone.recipes.cooked(phone.recipe("Brot").id)
            phone.run()

            suspend fun changedInMealieItComesBack(text: String) {
                mealie.change(id, "description" to text)
                phone.run(full = false)
                val back = phone.recipe("Brot")
                assertEquals(text, back.description)
                phone.run()
                assertEquals(1, phone.timesCooked(back.id))
                val planned = phone.data.mealPlans.read(day, days = 1)
                assertEquals(listOf(back.id), planned.map { it.recipe?.id })
                assertEquals(1, mealie.timeline.size)
            }

            phone.recipes.delete(phone.recipe("Brot").id)
            changedInMealieItComesBack("Deleted before a run")
            phone.recipes.add(Recipe(id = "", name = "Suppe"))
            phone.runDuring("/api/recipes", "POST") { phone.recipes.delete(phone.recipe("Brot").id) }
            changedInMealieItComesBack("Deleted during a run")
        }

    @Test
    fun `a recipe deleted on the phone goes from Mealie too, although it got stars and was cooked since the last run`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Brot", steps = steps("Backen.")))
            phone.run()
            mealie.rate(phone.mealieId(id), rating = 5.0, favorite = true)
            phone.recipes.rate(id, 4)
            phone.recipes.cooked(id)
            phone.recipes.delete(id)

            phone.run()

            assertTrue(phone.names().isEmpty())
            assertTrue(mealie.recipeNames.isEmpty())
        }

    @Test
    fun `a time cooked that Mealie no longer has goes from the phone too`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Brot"))
            phone.recipes.cooked(id)
            phone.run()
            assertEquals(1, mealie.timeline.size)
            mealie.clearTimeline()

            phone.run()

            assertEquals(0, phone.timesCooked(id))
            assertEquals(0, mealie.timeline.size)
        }

    @Test
    fun `a run without Mealie in reach changes nothing, and the next sends what waited`() =
        runBlocking<Unit> {
            val phone = phone()
            phone.run()
            phone.recipes.add(Recipe(id = "", name = "Brot"))

            mealie.isDown = true
            assertEquals(MealieSync.Outcome.TryAgain, phone.run())
            assertEquals(SyncFailure.Unreachable, phone.failure())
            assertEquals(listOf("Brot"), phone.names())

            mealie.isDown = false
            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertNull(phone.failure())
            assertEquals(listOf("Brot"), mealie.recipeNames)
        }

    @Test
    fun `an interrupted two-page download keeps the saved recipes and checks the server once`() =
        runBlocking<Unit> {
            val ids = List(101) { mealie.addRecipe("Brot $it") }
            val phone = phone()
            phone.runCutShort("/api/recipes/${ids.last()}", "GET")
            val saved = phone.links.recipeLinks().map { "/api/recipes/${it.mealieId}" }
            assertTrue(saved.isNotEmpty())
            val before = mealie.requests.size

            assertEquals(MealieSync.Outcome.Done, phone.run())

            // Before the first completed sync, isOtherMealie checks one known recipe on this server.
            val repeated = mealie.requests.drop(before).filter { it.method == "GET" && it.path in saved }
            assertEquals(1, repeated.size)
            assertEquals(ids.toSet(), phone.links.recipeLinks().mapTo(mutableSetOf()) { it.mealieId })
            assertEquals(mealie.recipeNames.sorted(), phone.names())
        }

    @Test
    fun `a run stopped in the middle loses nothing, and the next makes nothing twice`() =
        runBlocking<Unit> {
            val phone = phone()
            for (name in listOf("Brot", "Kuchen")) phone.recipes.add(Recipe(id = "", name = name, steps = steps("$name backen.")))
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            phone.runCutShort("/api/recipes", "POST")

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(listOf("Brot", "Kuchen"), mealie.recipeNames.sorted())
            assertEquals(listOf("Brot", "Kuchen"), phone.names())
            for (name in phone.names()) {
                assertEquals(listOf("$name backen."), phone.recipe(name).steps.map { it.text })
                assertEquals(listOf("$name backen."), mealie.stepsOf(phone.mealieId(phone.recipe(name).id)))
            }
        }

    @Test
    fun `a recipe whose content did not get to Mealie before the phone was disconnected gets there once it is connected again`() =
        runBlocking<Unit> {
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Brot", steps = steps("Brot backen.")))
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            phone.runCutShort("/api/recipes", "POST")
            phone.sync.disconnect(AfterDisconnect.KeepData)
            phone.signIn()

            phone.run()

            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(listOf("Brot"), phone.names())
            assertEquals(listOf("Brot backen."), phone.recipe("Brot").steps.map { it.text })
            assertEquals(listOf("Brot backen."), mealie.stepsOf(phone.mealieId(phone.recipe("Brot").id)))
        }

    @Test
    fun `a recipe whose content got to Mealie right before the phone was disconnected is not there twice afterwards`() =
        runBlocking<Unit> {
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Brot", steps = steps("Brot backen.")))
            phone.runCutShort("/api/recipes", "POST")
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            phone.runCutShort("/api/recipes/${phone.api.recipeJson("brot").id}", "PATCH")
            phone.sync.disconnect(AfterDisconnect.KeepData)
            phone.signIn()

            phone.run()

            assertEquals(listOf("Brot"), phone.names())
            assertEquals(listOf("Brot"), mealie.recipeNames)
        }

    @Test
    fun `a recipe deleted while it is added to Mealie is gone from both sides`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Brot"))

            phone.runDuring("/api/recipes", "POST") { phone.recipes.delete(id) }
            phone.run(full = false)

            assertEquals(emptyList<String>(), phone.names())
            assertEquals(emptyList<String>(), mealie.recipeNames)
        }

    @Test
    fun `a new recipe deleted after a run was cut short is gone from both sides`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = phone.recipes.add(Recipe(id = "", name = "Brot"))
            phone.runCutShort("/api/recipes", "POST")
            phone.recipes.delete(id)

            phone.run()

            assertEquals(emptyList<String>(), phone.names())
            assertEquals(emptyList<String>(), mealie.recipeNames)
        }

    @Test
    fun `a new item a run could not send is made by the next one, not lost`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.run()
            phone.shopping.add(list, listOf("Eier"))
            mealie.fail(ITEMS, 503)

            assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
            mealie.recover(ITEMS)
            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals(listOf("Eier"), phone.items(list).map { it.note })
            assertEquals(listOf("Eier"), mealie.itemsOf("Wocheneinkauf"))
        }

    @Test
    fun `an item removed in Mealie goes from the phone too, unless it changed there since`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("Brot", "Milch"))
            phone.run()
            mealie.removeItems(mealie.listNamed("Wocheneinkauf"))
            phone.shopping.toggle(list, phone.items(list).single { it.note == "Milch" }.id)

            repeat(2) { phone.run(full = false) }

            assertEquals(listOf("Milch"), phone.items(list).map { it.note })
            assertEquals(listOf("Milch"), mealie.itemsOf("Wocheneinkauf"))
        }

    @Test
    fun `a ticked item that someone opened again in Mealie stays when the phone clears the ticked ones`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("Milch", "Brot"))
            phone.shopping.setChecked(list, phone.items(list).map { it.id }, checked = true)
            phone.run()
            mealie.changeItem(mealie.items(mealie.listNamed("Wocheneinkauf")).first().id, "checked" to false)
            phone.shopping.clearChecked(list)

            phone.run(full = false)

            assertEquals(listOf("Milch"), mealie.itemsOf("Wocheneinkauf"))
            assertEquals(listOf("Milch" to false), phone.items(list).map { it.note to it.checked })
        }

    @Test
    fun `an item that gets the words of another is sent after it, or Mealie would put the two together`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("1 Brot", "1 l Milch", "2 l Milch"))
            phone.run()
            val (bread, milk, moreMilk) = phone.items(list).map { it.id }
            phone.shopping.toggle(list, bread)
            phone.shopping.add(list, listOf("1 Brot"))
            phone.run(full = false)
            val before = mealie.requests.size

            phone.shopping.toggle(list, bread)
            phone.shopping.toggle(list, phone.items(list).last { "Brot" in it.note }.id)
            phone.shopping.editItem(list, milk, "2 l Milch", null)
            phone.shopping.editItem(list, moreMilk, "3 l Milch", null)
            phone.run(full = false)

            val sent =
                mealie.requests
                    .drop(before)
                    .filter { it.method == "PUT" }
                    .map { it.body.json() }
            assertEquals(
                listOf(setOf("1 Brot" to "true", "3 l Milch" to "false"), setOf("1 Brot" to "false", "2 l Milch" to "false")),
                sent.map { it.text("note") to it.text("checked") }.chunked(2) { it.toSet() },
            )
        }

    @Test
    fun `an item ticked off on the phone keeps its label in Mealie and the words it got there meanwhile`() =
        runBlocking<Unit> {
            mealie.addLabel("Kühlregal")
            val second = mealie.addLabel("kühlregal")
            mealie.addList("Wocheneinkauf", "list", noteOf = mapOf("item" to "Milch"), labelOf = mapOf("item" to second))
            val phone = phone()
            phone.run()
            val (list) = phone.shopping.lists().first()
            mealie.changeItem(mealie.items("list").single().id, "note" to "2 l Milch")
            phone.shopping.toggle(list.id, phone.items(list.id).single().id)

            phone.run(full = false)

            val item = phone.items(list.id).single()
            assertEquals("2 l Milch" to true, item.note to item.checked)
            val there = mealie.items("list").single()
            assertEquals(listOf("2 l Milch", "true", second), listOf("note", "checked", "labelId").map(there::text))
        }

    @Test
    fun `an item ticked off and opened again while a run sends it is open on both sides`() =
        runBlocking<Unit> {
            mealie.addList("Wocheneinkauf", "list", noteOf = mapOf("item" to "Milch"))
            val phone = phone()
            phone.run()
            val (list) = phone.shopping.lists().first()
            val item = phone.items(list.id).single().id
            phone.shopping.toggle(list.id, item)

            phone.runDuring("$ITEMS/${mealie.items("list").single().id}") { phone.shopping.toggle(list.id, item) }
            phone.run()

            assertEquals(false, phone.items(list.id).single().checked)
            assertEquals("false", mealie.items("list").single().text("checked"))
        }

    @Test
    fun `lists, cookbooks and meals deleted in Mealie go from the phone too, unless they changed there since`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val bread = mealie.addRecipe("Brot")
            mealie.addList("Grillabend", "Kohle")
            mealie.addList("Wocheneinkauf", "Milch")
            mealie.addCookbook("Schnelles", "total_time < 30")
            mealie.addCookbook("Lieblinge", "rating >= 4")
            mealie.plan("$day", "breakfast", bread, id = 7)
            mealie.plan("$day", "dinner", bread, id = 8)
            val phone = phone()
            val lists = phone.shopping.lists()
            val meals = phone.data.mealPlans
            phone.run()
            mealie.clearHousehold()
            phone.shopping.add(lists.first().single { it.name == "Wocheneinkauf" }.id, listOf("Brot"))
            phone.data.cookbooks.update(phone.cookbooks().single { it.name == "Lieblinge" }.id, "Beste", "", choice = null)
            meals.move(meals.read(day, days = 1).single { it.meal == Meal.Dinner }.id, day, Meal.Lunch)

            phone.run()

            assertEquals(listOf("Wocheneinkauf"), lists.first().map { it.name })
            assertEquals(listOf("Brot", "Milch"), mealie.itemsOf("Wocheneinkauf").sorted())
            assertEquals(listOf("Beste"), phone.cookbooks().map { it.name })
            assertEquals(listOf(Meal.Lunch), meals.read(day, days = 1).map { it.meal })
            assertEquals(listOf("lunch"), mealie.planned.map { it.text("entryType") })
        }

    @Test
    fun `lists, cookbooks and meals deleted on the phone go from Mealie too`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val bread = mealie.addRecipe("Brot")
            mealie.addList("Wocheneinkauf", "Milch")
            mealie.addCookbook("Schnelles", "total_time < 30")
            mealie.plan("$day", "breakfast", bread, id = 7)
            val phone = phone()
            phone.run()
            phone.shopping.deleteList(
                phone.shopping
                    .lists()
                    .first()
                    .single()
                    .id,
            )
            phone.data.cookbooks.delete(phone.cookbooks().single().id)
            phone.data.mealPlans.delete(
                phone.data.mealPlans
                    .read(day, days = 1)
                    .single()
                    .id,
            )

            phone.run(full = false)

            assertEquals(emptyList<Any>(), mealie.listNames + mealie.cookbookNames + mealie.planned)
        }

    @Test
    fun `what the phone changes or deletes during a run stays so, and the next run sends it`() =
        runBlocking<Unit> {
            val phone = phone()
            val shopping = phone.shopping
            val list = shopping.createList("Wocheneinkauf")
            shopping.add(list, listOf("Milch", "Brot"))
            val (milk, bread) = phone.items(list)
            val aisles = phone.aisles(list)
            shopping.editItem(list, milk.id, text = null, aisles.first())

            phone.runDuring(ITEMS) {
                shopping.renameList(list, "Samstag")
                shopping.deleteAisle(aisles.first().id)
                shopping.orderAisles(list, aisles.map { it.id }.reversed())
                shopping.toggle(list, milk.id)
                shopping.delete(list, bread.id)
            }

            assertEquals(listOf("Samstag"), shopping.lists().first().map { it.name })
            repeat(2) { phone.run() }

            assertEquals(listOf("Samstag"), mealie.listNames)
            assertEquals(LocalData.AISLES - aisles.first().name, mealie.labelNames)
            assertEquals(aisles.drop(1).reversed(), phone.aisles(list))
            val there = mealie.items(mealie.listNamed("Samstag")).single()
            assertEquals(listOf("Milch", "true"), listOf("note", "checked").map(there::text))
            val here = phone.items(list).single()
            assertTrue(here.checked)
            assertNull(here.aisle)
        }

    @Test
    fun `a list that gets a new name on one phone and a new order of its aisles on another has both in the end`() =
        runBlocking<Unit> {
            val one = phone()
            val other = phone()
            one.shopping.createList("Wocheneinkauf")
            for (phone in listOf(one, other)) phone.run()

            suspend fun SyncPhone.list() =
                shopping
                    .lists()
                    .first()
                    .single()
                    .id

            for ((name, renaming, ordering) in listOf(Triple("Samstag", one, other), Triple("Markt", other, one))) {
                val order = ordering.aisles(ordering.list()).reversed()
                renaming.shopping.renameList(renaming.list(), name)
                ordering.shopping.orderAisles(ordering.list(), order.map { it.id })

                for (phone in listOf(one, other, one)) phone.run()

                assertEquals(listOf(name), mealie.listNames)
                for (phone in listOf(one, other)) {
                    assertEquals(
                        name,
                        phone.shopping
                            .lists()
                            .first()
                            .single()
                            .name,
                    )
                    assertEquals(order.map { it.name }, phone.aisles(phone.list()).map { it.name })
                }
            }
        }

    @Test
    fun `a new name and order of a list are taken back on both sides, also while a run sends them`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.run()
            val aisles = phone.aisles(list)
            phone.shopping.renameList(list, "Markt")
            phone.shopping.orderAisles(list, aisles.map { it.id }.reversed())

            phone.runDuring("/api/households/shopping/lists/${mealie.listNamed("Wocheneinkauf")}/label-settings", "PUT") {
                phone.shopping.renameList(list, "Wocheneinkauf")
                phone.shopping.orderAisles(list, aisles.map { it.id })
            }
            repeat(2) { phone.run(full = false) }

            assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
            assertEquals(aisles, phone.aisles(list))
        }

    @Test
    fun `a new aisle stays where the phone put it before the sync`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.run()
            val before = phone.aisles(list)
            val aisles = listOf(phone.shopping.createAisle("Kühlregal")) + before
            phone.shopping.orderAisles(list, aisles.map { it.id })

            repeat(2) { phone.run(full = false) }

            assertEquals(aisles, phone.aisles(list))
        }

    @Test
    fun `an aisle renamed on one side is renamed on the other, unless Mealie has that name already`() =
        runBlocking<Unit> {
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.run()
            val (fruit, dairy, baking) = phone.aisles(list)
            phone.shopping.renameAisle(fruit.id, "Obst")
            mealie.renameLabel(phone.links.link(MealieKind.Aisle, dairy.id)!!.mealieId, "Kühlregal")
            phone.shopping.renameAisle(baking.id, "Brot")
            mealie.addLabel("Brot")

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Obst", "Kühlregal", baking.name, "Brot"), mealie.labelNames)
            assertEquals(mealie.labelNames, phone.aisles(list).map { it.name })
        }

    @Test
    fun `without the right to add categories and labels, those stay on the phone and all else syncs`() =
        runBlocking<Unit> {
            mealie.addLabel("Kühlregal")
            mealie.readOnly += listOf("/api/organizers/", "/api/groups/labels")
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Brot", categories = listOf(Organizer.new("Backen"))))
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.shopping.add(list, listOf("Milch"))
            val own = phone.aisles(list).last()
            phone.shopping.editItem(list, phone.items(list).single().id, null, own)
            phone.run()
            val aisles = phone.aisles(list).sortedBy { it != own }
            phone.shopping.orderAisles(list, aisles.map { it.id })

            repeat(2) {
                val asked = mealie.requests.size
                assertEquals(MealieSync.Outcome.Done, phone.run())
                assertEquals("asked once, not for each", 1, mealie.requests.drop(asked).count { it.method == "POST" })
            }

            assertNull(phone.failure())
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(listOf("Milch"), mealie.itemsOf("Wocheneinkauf"))
            assertEquals(listOf("Backen"), phone.recipe("Brot").categories.map { it.name })
            assertEquals(own, phone.items(list).single().aisle)
            assertEquals(aisles, phone.aisles(list))

            mealie.addLabel(own.name)
            phone.run()
            assertEquals(own, phone.items(list).single().aisle)
        }

    @Test
    fun `what this account may not delete in Mealie comes back, and the run is not tried again`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            mealie.addRecipe("Brot")
            mealie.addCookbook("Suppen", """recipe_category.id IN ["$soups"]""")
            val ofNeighbors = mealie.addCookbook("Lieblinge", "rating >= 4")
            val phone = phone()
            phone.run()
            mealie.readOnly += listOf("/api/organizers/", "/api/recipes/")
            mealie.fail("/api/households/cookbooks/$ofNeighbors", 404)
            phone.data.organizers.delete(phone.categories().single().id)
            phone.recipes.delete(phone.recipe("Brot").id)
            phone.data.cookbooks.delete(phone.cookbooks().single { it.name == "Lieblinge" }.id)

            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Brot", "Linsensuppe"), phone.names())
            assertEquals(listOf("Suppen"), phone.recipe("Linsensuppe").categories.map { it.name })
            val (book, neighbors) = phone.cookbooks()
            assertEquals("Lieblinge", neighbors.name)
            assertEquals(listOf("Linsensuppe"), phone.recipes.read(RecipeQuery(cookbook = book.id)).map { it.name })
            phone.run()
            assertEquals("the cook may not have seen it yet", SyncFailure.Refused, phone.failure())
            phone.sync.syncNow()
            until { phone.failure() == null }
        }

    @Test
    fun `a favorite deleted on the phone goes from Mealie too, unless its version can't delete the favorite of someone else`() =
        runBlocking<Unit> {
            for (name in listOf("Brot", "Suppe")) mealie.rate(mealie.addRecipe(name), rating = 4.0, favorite = true)
            val phone = phone()
            phone.run()
            mealie.favoritesOfOthers += phone.mealieId(phone.recipe("Suppe").id)
            for (name in listOf("Brot", "Suppe")) phone.recipes.delete(phone.recipe(name).id)
            phone.data.mealPlans.add(LocalDate.of(2026, 11, 24), Meal.Dinner, null, title = "Reste")

            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals(1, mealie.planned.size)
            val left = if (version == FakeMealie.Version.V2) listOf("Suppe") else emptyList()
            assertEquals(left, mealie.recipeNames)
            assertEquals(left, phone.names())
            for (name in left) assertTrue(phone.recipe(name).isFavorite)
        }

    @Test
    fun `a recipe gone from the phone that Mealie refuses to look up holds up nothing else`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            mealie.addCookbook("Lieblinge", "rating >= 4", id)
            val phone = phone()
            phone.run()
            phone.recipes.delete(phone.recipe("Brot").id)
            phone.shopping.createList("Wocheneinkauf")
            mealie.plan("2026-11-24", "dinner", id, id = 7)
            mealie.fail("/api/recipes/$id", 403)

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
        }

    @Test
    fun `a recipe Mealie does not give takes none of the others with it`() =
        runBlocking<Unit> {
            val (_, cake, pie) = listOf("Brot", "Kuchen", "Torte", "Suppe").map { mealie.addRecipe(it) }
            val phone = phone()
            mealie.fail("/api/recipes/$cake", 503)
            assertEquals(MealieSync.Outcome.TryAgain, phone.run())
            assertEquals(listOf("Brot"), phone.names())

            mealie.fail("/api/recipes/$cake", 403)
            mealie.fail("/api/recipes/$pie", 500, "ValidationError")
            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Brot", "Suppe"), phone.names())
        }

    @Test
    fun `a recipe with more text than Android can read again is left out`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot", "description" to "a".repeat(2_000_000))
            val soup = mealie.addRecipe("Suppe")
            val phone = phone()

            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Suppe"), phone.names())

            val cake = mealie.addRecipe("Kuchen")
            phone.run()
            for (id in listOf(soup, cake)) mealie.change(id, "recipeInstructions" to stepsInMealie("b".repeat(2_000_000)))
            phone.change(phone.recipe("Suppe").id) { it.copy(description = "Mit Linsen") }
            phone.recipes.delete(phone.recipe("Kuchen").id)
            assertEquals(MealieSync.Outcome.Done, phone.run())
            assertEquals("Mit Linsen", phone.recipe("Suppe").description)
            assertEquals("the phone does not write over what it has not read", "", mealie.recipe(soup).text("description").orEmpty())

            for (id in listOf(soup, cake)) mealie.change(id, "recipeInstructions" to stepsInMealie("Kochen."))
            phone.run()
            assertEquals(listOf("Kuchen", "Suppe"), phone.names())
            assertEquals(listOf("Kochen."), phone.recipe("Suppe").steps.map { it.text })
            assertEquals("Mit Linsen", mealie.recipe(soup).text("description"))
        }

    @Test
    fun `a change Mealie does not take is kept beside, and Mealie's recipe stays`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot", "recipeInstructions" to stepsInMealie("Kneten."))
            mealie.setPhoto(id, jpeg())
            mealie.addRecipe("Kuchen")
            val phone = phone()
            phone.run()
            mealie.readOnly += "/api/recipes/$id"
            val before = phone.recipe("Brot")
            val own = phone.data.photos.save(jpeg())
            phone.change(before.id) { it.copy(steps = steps("Lange kneten."), photo = own) }
            phone.change(phone.recipe("Kuchen").id) { it.copy(description = "Mit Äpfeln") }

            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Kneten."), phone.recipe("Brot").steps.map { it.text })
            assertEquals(before.photo, phone.recipe("Brot").photo)
            assertEquals(listOf("Lange kneten."), phone.otherVersion("Brot").steps.map { it.text })
            assertEquals(own, phone.otherVersion("Brot").photo)
            assertEquals("Mit Äpfeln", mealie.recipe(phone.mealieId(phone.recipe("Kuchen").id)).text("description"))
            phone.recipes.file(before.id, Organizers(listOf(Organizer.new("Backen")), emptyList()))
            repeat(2) { phone.run() }
            assertEquals("filing it is not worth a copy", emptyList<Organizer>(), phone.recipe("Brot").categories)
            assertEquals(3, phone.names().size)
            assertEquals(3, mealie.recipeNames.size)
        }

    @Test
    fun `a recipe with a new photo on both sides has Mealie's if Mealie does not take what the phone changed`() =
        runBlocking<Unit> {
            val id = mealie.addRecipe("Brot")
            mealie.setPhoto(id, jpeg(Color.RED))
            val phone = phone()
            phone.run()
            val before = phone.recipe("Brot")
            mealie.setPhoto(id, jpeg(Color.BLUE))
            mealie.readOnly += "/api/recipes/$id"
            val own = phone.data.photos.save(jpeg(Color.GREEN))
            phone.change(before.id) { it.copy(description = "Mit Sauerteig", photo = own) }

            phone.run(full = false)

            assertEquals(mealie.recipe(id).text("image"), phone.links.recipeLinkOfPhoto(phone.recipe("Brot").photo!!.id)?.photoVersion)
        }

    @Test
    fun `new recipes whose content Mealie refuses stay whole on the phone until it takes them`() =
        runBlocking<Unit> {
            mealie.readOnly += "/api/recipes/"
            val phone = phone()
            for (name in listOf("Brot", "Kuchen")) phone.recipes.add(Recipe(id = "", name = name, steps = steps("$name backen.")))

            repeat(2) { assertEquals(MealieSync.Outcome.Done, phone.run()) }

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals("Mealie does not fill up with empty recipes", 1, mealie.recipeNames.size)
            assertEquals(listOf("Brot", "Kuchen"), phone.names())
            mealie.readOnly.clear()
            phone.run()
            for (name in listOf("Brot", "Kuchen")) {
                assertEquals(listOf("$name backen."), phone.recipe(name).steps.map { it.text })
                assertEquals(listOf("$name backen."), mealie.stepsOf(phone.mealieId(phone.recipe(name).id)))
            }
        }

    @Test
    fun `a planned meal this account may not change in Mealie stays as it is there, with the phone's beside it`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            mealie.plan("$day", "dinner", mealie.addRecipe("Brot"), id = 7)
            val phone = phone()
            val meals = phone.data.mealPlans
            phone.run()
            mealie.readOnly += "/api/households/mealplans"
            mealie.fail("/api/households/shopping/lists", 503)
            meals.move(meals.read(day, days = 1).single().id, day.plusDays(1), Meal.Lunch)

            assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
            mealie.readOnly.clear()
            mealie.recover("/api/households/shopping/lists")
            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

            assertEquals("told although that run failed in the end", SyncFailure.Refused, phone.failure())
            assertEquals(listOf(day to Meal.Dinner, day.plusDays(1) to Meal.Lunch), meals.read(day, days = 2).map { it.date to it.meal })
        }

    @Test
    fun `a snack planned on the phone stays one, though a Mealie before 3_7 only takes it as a side dish`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val phone = phone()
            val meals = phone.data.mealPlans
            meals.add(day, Meal.Snack, recipeId = null, title = "Obst")

            repeat(2) { phone.run() }

            assertNull(phone.failure())
            assertEquals(if (version == FakeMealie.Version.V2) "side" else "snack", mealie.planned.single().text("entryType"))
            assertEquals(Meal.Snack, meals.read(day, days = 1).single().meal)
        }

    @Test
    fun `a planned meal changed on both sides is planned on both as either has it`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            mealie.plan("$day", "dinner", mealie.addRecipe("Brot"), id = 7)
            val phone = phone()
            val meals = phone.data.mealPlans
            phone.run()
            mealie.changeMeal(7, "entryType" to "breakfast")
            meals.move(meals.read(day, days = 1).single().id, day, Meal.Lunch)

            phone.run()

            assertEquals(listOf(Meal.Breakfast, Meal.Lunch), meals.read(day, days = 1).map { it.meal })
            assertEquals(listOf("breakfast", "lunch"), mealie.planned.mapNotNull { it.text("entryType") }.sorted())
        }

    @Test
    fun `a meal moved to a day Mealie is not asked for stays there on both sides`() =
        runBlocking<Unit> {
            val day = LocalDate.parse("2026-11-24")
            val nextYear = day.plusYears(1)
            mealie.plan("$day", "dinner", mealie.addRecipe("Brot"), id = 7)
            val phone = phone()
            val meals = phone.data.mealPlans
            phone.run()
            meals.move(meals.read(day, days = 1).single().id, nextYear, Meal.Dinner)

            repeat(2) { phone.run() }

            assertEquals(1, meals.read(nextYear, days = 1).size)
            assertEquals(listOf("$nextYear"), mealie.planned.map { it.text("date") })
        }

    @Test
    fun `a category renamed on the phone and deleted in Mealie is made there again, with its recipes`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            val recipe = mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            val phone = phone()
            phone.run()
            phone.data.organizers.rename(phone.categories().single().id, "Eintöpfe")
            mealie.removeOrganizer("categories", soups)

            phone.run()

            assertEquals(listOf("Eintöpfe"), phone.recipe("Linsensuppe").categories.map { it.name })
            assertEquals(listOf("Eintöpfe"), mealie.recipe(recipe)["recipeCategory"].objects().map { it.text("name") })
        }

    @Test
    fun `recipes of a category that was put together with another in Mealie are filed under that one on the phone too`() =
        runBlocking<Unit> {
            val (soups, stews) = listOf("Suppen", "Eintöpfe").map { mealie.addOrganizer("categories", it) }
            mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            val phone = phone()
            phone.run()
            mealie.mergeCategories(soups, into = stews)

            phone.run(full = false)

            assertEquals(listOf("Eintöpfe"), phone.recipe("Linsensuppe").categories.map { it.name })
        }

    @Test
    fun `a category deleted on the phone goes from Mealie too, but its recipes stay`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            val phone = phone()
            phone.run()
            phone.data.organizers.delete(phone.categories().single().id)

            phone.run()

            assertEquals(emptyList<String>(), mealie.organizerNames("categories"))
            assertEquals(listOf("Linsensuppe"), mealie.recipeNames)
            assertEquals(emptyList<Organizer>(), phone.recipe("Linsensuppe").categories)
        }

    @Test
    fun `a category and a tag deleted on the phone and made again stay on both sides, with their recipe`() =
        runBlocking<Unit> {
            val soups = mealie.filed("categories", mealie.addOrganizer("categories", "Suppen"))
            val quick = mealie.filed("tags", mealie.addOrganizer("tags", "schnell"))
            val recipe = mealie.addRecipe("Linsensuppe", "recipeCategory" to soups, "tags" to quick)
            val phone = phone()
            phone.run()
            val here = phone.recipe("Linsensuppe")
            for (organizer in here.categories + here.tags) phone.data.organizers.delete(organizer.id)
            phone.change(here.id) { it.copy(categories = listOf(Organizer.new("Suppen")), tags = listOf(Organizer.new("Schnell"))) }

            repeat(2) { phone.run() }

            assertEquals(listOf("Suppen", "Schnell"), phone.recipe("Linsensuppe").let { it.categories + it.tags }.map { it.name })
            val there = mealie.recipe(recipe)
            assertEquals(listOf("Suppen", "Schnell"), listOf("recipeCategory", "tags").map { there[it].objects().single().text("name") })
        }

    @Test
    fun `a category or an aisle can take a name that another gave up since the last run`() =
        runBlocking<Unit> {
            for (name in listOf("Suppen", "Eintöpfe", "Kuchen", "Torten")) mealie.addOrganizer("categories", name)
            mealie.addLabel("Kühlregal")
            val phone = phone()
            val list = phone.shopping.createList("Wocheneinkauf")
            phone.run()
            val categories = phone.categories().associate { it.name to it.id }
            phone.data.organizers.delete(categories.getValue("Eintöpfe"))
            phone.data.organizers.rename(categories.getValue("Suppen"), "Eintöpfe")
            phone.data.organizers.rename(categories.getValue("Torten"), "Süßes")
            phone.data.organizers.rename(categories.getValue("Kuchen"), "Torten")
            val (cooled, fruit, dairy, baking) = mealie.labelNames.map { name -> phone.aisles(list).single { it.name == name } }
            phone.shopping.deleteAisle(fruit.id)
            phone.shopping.renameAisle(cooled.id, fruit.name)
            phone.shopping.renameAisle(baking.id, "Backen")
            phone.shopping.renameAisle(dairy.id, baking.name)

            phone.run()

            assertNull(phone.failure())
            assertEquals(listOf("Eintöpfe", "Torten", "Süßes"), mealie.organizerNames("categories"))
            assertEquals(listOf("Eintöpfe", "Süßes", "Torten"), phone.categories().map { it.name })
            assertEquals(listOf(fruit.name, baking.name, "Backen"), mealie.labelNames)
            assertEquals(mealie.labelNames.sorted(), phone.aisles(list).map { it.name }.sorted())
        }

    @Test
    fun `a category put together with another on the phone does not come back`() =
        runBlocking<Unit> {
            val filed = listOf("Suppe", "Suppen").flatMap { mealie.filed("categories", mealie.addOrganizer("categories", it)) }
            mealie.addRecipe("Linsensuppe", "recipeCategory" to JsonArray(filed))
            val phone = phone()
            phone.run()
            phone.data.organizers.rename(phone.categories().first().id, "Suppen")

            phone.run()

            assertEquals(listOf("Suppen"), phone.categories().map { it.name })
            assertEquals(listOf("Suppen"), mealie.organizerNames("categories"))
        }

    @Test
    fun `categories that swap their names in Mealie swap them on the phone`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            val stews = mealie.addOrganizer("categories", "Eintöpfe")
            mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            val phone = phone()
            phone.run()
            mealie.renameOrganizer("categories", soups, "Neu")
            mealie.renameOrganizer("categories", stews, "Suppen")
            mealie.renameOrganizer("categories", soups, "Eintöpfe")

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(listOf("Eintöpfe", "Suppen"), phone.categories().map { it.name })
            assertEquals(listOf("Eintöpfe"), phone.recipe("Linsensuppe").categories.map { it.name })
        }

    @Test
    fun `a tag deleted and made again in Mealie comes back to the phone`() =
        runBlocking<Unit> {
            val old = mealie.addOrganizer("tags", "Schnell")
            val recipe = mealie.addRecipe("Omelett", "tags" to mealie.filed("tags", old))
            val phone = phone()
            phone.run()
            mealie.removeOrganizer("tags", old)
            mealie.change(recipe, "tags" to mealie.filed("tags", mealie.addOrganizer("tags", "Schnell")))

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(listOf("Schnell"), phone.recipe("Omelett").tags.map { it.name })
            assertEquals(listOf("Schnell"), mealie.recipe(recipe)["tags"].objects().map { it.text("name") })
        }

    @Test
    fun `tags whose names are the same to Mealie become one`() =
        runBlocking<Unit> {
            val quick = mealie.addOrganizer("tags", "Schnell")
            mealie.addRecipe("Omelett", "tags" to mealie.filed("tags", quick))
            val phone = phone()
            phone.run()
            phone.recipes.add(Recipe(id = "", name = "Chili", tags = listOf("Fix", "One Pot").map(Organizer::new)))
            mealie.renameOrganizer("tags", quick, "fix")
            mealie.addOrganizer("tags", "One-Pot")

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(listOf("fix", "One-Pot"), mealie.organizerNames("tags"))
            assertEquals(listOf("fix"), phone.recipe("Omelett").tags.map { it.name })
            assertEquals(setOf("fix", "One-Pot"), phone.recipe("Chili").tags.mapTo(mutableSetOf()) { it.name })
        }

    @Test
    fun `tags Mealie can't tell from others keep their names on the phone, and all else syncs`() =
        runBlocking<Unit> {
            val ids = listOf("15 Liter", "Mothers Day", "Viel").map { mealie.addOrganizer("tags", it) }
            mealie.addRecipe("Bowle", "tags" to mealie.filed("tags", ids.last()))
            val phone = phone()
            phone.run()
            val (tag) = phone.recipe("Bowle").tags
            phone.data.organizers.rename(tag.id, "1,5 Liter")
            phone.recipes.add(Recipe(id = "", name = "Torte", tags = listOf(Organizer.new("Mother’s Day"))))

            repeat(2) { assertEquals(MealieSync.Outcome.Done, phone.run()) }

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Bowle", "Torte"), mealie.recipeNames)
            assertEquals(listOf("15 Liter", "Mothers Day", "Viel"), mealie.organizerNames("tags"))
            assertEquals(listOf("1,5 Liter"), phone.recipe("Bowle").tags.map { it.name })
            assertEquals(listOf("Mother’s Day"), phone.recipe("Torte").tags.map { it.name })
        }

    @Test
    fun `a tag can't take a name another has in Mealie, and gets its own back`() =
        runBlocking<Unit> {
            mealie.addRecipe("Omelett", "tags" to mealie.filed("tags", mealie.addOrganizer("tags", "Schnell")))
            val phone = phone()
            phone.run()
            val (tag) = phone.recipe("Omelett").tags
            phone.data.organizers.rename(tag.id, "Fix")
            mealie.addOrganizer("tags", "Fix")

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(SyncFailure.Refused, phone.failure())
            assertEquals(listOf("Schnell", "Fix"), mealie.organizerNames("tags"))
            assertEquals(listOf("Schnell"), phone.recipe("Omelett").tags.map { it.name })
        }

    @Test
    fun `a category made in Mealie during a run comes with its recipe`() =
        runBlocking<Unit> {
            val phone = phone()

            phone.runDuring("/api/recipes", "GET") {
                val soups = mealie.addOrganizer("categories", "Suppen")
                mealie.addRecipe("Linsensuppe", "recipeCategory" to mealie.filed("categories", soups))
            }

            assertEquals(listOf("Suppen"), phone.recipe("Linsensuppe").categories.map { it.name })
        }

    @Test
    fun `a cookbook changed on both sides stays as the phone has it, with Mealie's beside it`() =
        runBlocking<Unit> {
            val soups = mealie.addOrganizer("categories", "Suppen")
            val theirs = mealie.addCookbook("Suppen", """recipe_category.id IN ["$soups"]""")
            val phone = phone()
            phone.run()
            mealie.changeCookbook(theirs, "name" to "Eintöpfe")
            phone.data.cookbooks.update(phone.cookbooks().single().id, "Unsere Suppen", "", choice = null)

            phone.run()

            val (ours, beside) = phone.cookbooks()
            assertEquals("Unsere Suppen", ours.name)
            assertTrue(beside.name.startsWith("Eintöpfe (other version"))
            assertEquals(ours.rule, beside.rule)
            assertEquals(listOf(ours.name, beside.name), mealie.cookbookNames)
        }

    @Test
    fun `a cookbook with a filter only Mealie understands holds what Mealie finds, and no empty one is kept beside it`() =
        runBlocking<Unit> {
            val theirs = mealie.addCookbook("Lieblinge", "rating >= 4", mealie.addRecipe("Linsensuppe"))
            mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            val here = phone.cookbooks().single()
            assertEquals(listOf("Linsensuppe"), phone.recipes.read(RecipeQuery(cookbook = here.id)).map { it.name })
            mealie.changeCookbook(theirs, "name" to "Beste")
            phone.data.cookbooks.update(here.id, "Unsere Lieblinge", "", choice = null)

            phone.run()

            assertEquals(listOf("Unsere Lieblinge"), phone.cookbooks().map { it.name })
            assertEquals(listOf("Unsere Lieblinge"), mealie.cookbookNames)
        }

    @Test
    fun `a cookbook still collects by its other category when one of two is deleted`() =
        runBlocking<Unit> {
            val phone = phone()
            for (name in listOf("Nudeln", "Suppen")) phone.data.organizers.create(OrganizerKind.Category, name)
            val choice = FilingChoice(phone.categories().map { it.id })
            phone.data.cookbooks.create("Lieblinge", "", choice)
            phone.run()
            phone.data.organizers.delete(phone.categories().first().id)

            repeat(2) { phone.run() }

            assertEquals(choice.rule(), phone.cookbooks().single().rule)
        }

    @Test
    fun `a cookbook whose category comes to the phone later collects by it from then on`() =
        runBlocking<Unit> {
            val soups = "9b893e0b-3328-4b0a-9241-5893b79db679"
            mealie.addCookbook("Suppen", """recipe_category.id IN ["$soups"]""")
            val phone = phone()
            phone.run()
            mealie.addOrganizer("categories", "Suppen", soups)

            phone.run()

            assertEquals(FilingChoice(listOf(phone.categories().single().id)).rule(), phone.cookbooks().single().rule)
        }

    @Test
    fun `a run with nothing to do only reads, and nothing twice`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot", "tags" to mealie.filed("tags", mealie.addOrganizer("tags", "Schnell")))
            mealie.addList("Wocheneinkauf", "Milch")
            val phone = phone()
            phone.recipes.add(Recipe(id = "", name = "Kuchen", categories = listOf(Organizer.new("Backen"))))
            phone.planLeftovers()
            repeat(2) { phone.run() }
            val before = mealie.requests.size

            phone.run()

            val asked = mealie.requests.drop(before).map { "$it" }
            assertEquals(emptyList<String>(), asked.filter { !it.startsWith("GET ") })
            assertEquals(asked.distinct(), asked)
        }

    @Test
    fun `a token Mealie no longer takes ends the run without a change and asks to sign in again`() =
        runBlocking<Unit> {
            val phone = phone()
            val id = mealie.addRecipe("Brot")
            phone.run()
            mealie.change(id, "description" to "Aus Mealie")
            mealie.fail("/api/recipes/$id", 401)

            assertEquals(MealieSync.Outcome.Done, phone.run())

            assertEquals(SyncFailure.SignedOut, phone.failure())
            assertEquals(listOf("Brot"), phone.names())
        }

    @Test
    fun `Sync now starts at once, although a failed run waits to be tried again`() =
        runBlocking<Unit> {
            val failing =
                object : WorkerFactory() {
                    override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters) =
                        object : Worker(appContext, workerParameters) {
                            override fun doWork(): Result = Result.retry()
                        }
                }
            val setup = Configuration.Builder().setExecutor(SynchronousExecutor()).setWorkerFactory(failing)
            WorkManagerTestInitHelper.initializeTestWorkManager(context, setup.build())

            suspend fun runs() = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(MealieSync.WORK).first()
            val phone = phone()
            phone.sync.syncNow()
            until { runs().isNotEmpty() }
            val failed = runs().single().id
            WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(failed)
            until { runs().single().runAttemptCount == 1 }

            phone.sync.syncNow()

            until { runs().none { it.id == failed } }
            assertEquals(0, runs().single().runAttemptCount)
        }

    @Test
    fun `disconnecting removes what is Mealie's and revokes the token`() =
        runBlocking<Unit> {
            val phone = phone()
            mealie.addRecipe("Brot")
            phone.run()
            phone.recipes.add(Recipe(id = "", name = "Nur hier"))

            phone.sync.disconnect(AfterDisconnect.RemoveData)

            assertEquals(listOf("Nur hier"), phone.names())
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertTrue(mealie.requests.any { it.method == "DELETE" && it.path.startsWith("/api/users/api-tokens/") })
            assertNull(phone.connection.session.value)
            assertTrue(phone.links.recipeLinks().isEmpty())
        }

    @Test
    fun `removing Mealie's data from the phone keeps what the phone changed and did not send`() =
        runBlocking<Unit> {
            val baking = mealie.filed("categories", mealie.addOrganizer("categories", "Backen"))
            for (name in listOf("Brot", "Eintopf", "Pizza", "Salat")) mealie.addRecipe(name, "recipeCategory" to baking)
            val cake = mealie.addRecipe("Kuchen", "recipeCategory" to baking)
            val day = LocalDate.parse("2026-11-24")
            mealie.plan("$day", "breakfast", cake, id = 7)
            mealie.plan("$day", "dinner", cake, id = 8)
            mealie.addLabel("Kühlregal")
            mealie.addList("Wocheneinkauf", "Milch")
            mealie.addOrganizer("categories", "Suppen")
            val phone = phone()
            phone.run()
            phone.data.cookbooks.create("Suppen", "", FilingChoice(listOf(phone.categories().last().id)))
            phone.change(phone.recipe("Kuchen").id) { it.copy(description = "Noch nicht in Mealie") }
            phone.recipes.rate(phone.recipe("Eintopf").id, 5)
            phone.recipes.cooked(phone.recipe("Pizza").id)
            val (list) = phone.shopping.lists().first()
            val cooled = phone.aisles(list.id).single { it.name == "Kühlregal" }
            phone.shopping.editItem(list.id, phone.items(list.id).single().id, null, cooled)
            val meals = phone.data.mealPlans
            meals.move(meals.read(day, days = 1).single { it.meal == Meal.Dinner }.id, day, Meal.Lunch)
            meals.add(day, Meal.Snack, phone.recipe("Salat").id)

            phone.sync.disconnect(AfterDisconnect.RemoveData)

            assertEquals(listOf("Eintopf", "Kuchen", "Pizza", "Salat"), phone.names())
            assertEquals(listOf("Backen"), phone.recipe("Kuchen").categories.map { it.name })
            assertEquals("the new cookbook still collects by it", listOf("Backen", "Suppen"), phone.categories().map { it.name })
            assertEquals(cooled, phone.items(list.id).single().aisle)
            assertEquals(listOf(Meal.Lunch, Meal.Snack), meals.read(day, days = 1).map { it.meal })
        }

    @Test
    fun `connected again after keeping the data, nothing is there twice`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot", "recipeCategory" to mealie.filed("categories", mealie.addOrganizer("categories", "Backen")))
            mealie.addList("Wocheneinkauf", "Milch")
            val phone = phone()
            val cake = phone.recipes.add(Recipe(id = "", name = "Kuchen"))
            phone.recipes.cooked(cake)
            phone.run()
            val (list) = phone.shopping.lists().first()
            phone.shopping.toggle(list.id, phone.items(list.id).single().id)
            phone.planLeftovers()
            phone.run()

            phone.sync.disconnect(AfterDisconnect.KeepData)
            phone.signIn()
            phone.run()

            assertEquals(listOf("Brot", "Kuchen"), phone.names())
            assertEquals(listOf("Brot", "Kuchen"), mealie.recipeNames.sorted())
            assertEquals(listOf("Backen"), mealie.organizerNames("categories"))
            assertEquals(listOf("Milch"), mealie.itemsOf("Wocheneinkauf"))
            assertTrue(phone.items(list.id).single().checked)
            assertEquals(1, phone.timesCooked(cake))
            assertEquals(1, mealie.timeline.size)
            assertEquals(1, mealie.planned.size)
        }

    @Test
    fun `connected again after keeping the data, two versions of one recipe keep what each of them says`() =
        runBlocking<Unit> {
            val phone = phone()
            val page = "https://example.com/linsen"
            val soup = phone.recipes.add(Recipe(id = "", name = "Linsensuppe", sourceUrl = page, steps = steps("In Brühe kochen.")))
            phone.recipes.add(Recipe(id = "", name = "Linsensuppe mit Speck", sourceUrl = page, steps = steps("In Wasser kochen.")))
            phone.run()
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            mealie.change(phone.mealieId(soup), "recipeInstructions" to stepsInMealie("Lange in Brühe kochen."))

            phone.sync.disconnect(AfterDisconnect.KeepData)
            phone.signIn()
            phone.run()

            val both = mapOf("Linsensuppe" to "Lange in Brühe kochen.", "Linsensuppe mit Speck" to "In Wasser kochen.")
            assertEquals(
                both,
                phone.names().associateWith {
                    phone
                        .recipe(it)
                        .steps
                        .single()
                        .text
                },
            )
            assertEquals(both, mealie.recipeNames.sorted().associateWith { mealie.stepsOf(phone.mealieId(phone.recipe(it).id)).single() })
        }

    @Test
    fun `items ticked off and lists renamed while Mealie was disconnected are on both sides as they were last`() =
        runBlocking<Unit> {
            val phone = phone()
            val shopping = phone.shopping
            val (list, party) = listOf("Wocheneinkauf", "Grillabend").map { shopping.createList(it) }
            shopping.add(list, listOf("Eier", "Milch", "Nudeln"))
            shopping.add(party, listOf("Kohle"))
            phone.run()
            val (eggs, milk) = phone.items(list)
            shopping.toggle(list, milk.id)
            phone.run()
            phone.sync.disconnect(AfterDisconnect.KeepData)
            shopping.toggle(list, eggs.id)
            shopping.toggle(list, milk.id)
            shopping.renameList(party, "Samstag")
            mealie.timeIs(Instant.parse("2027-01-01T00:00:00Z"))
            val noodles = mealie.items(mealie.listNamed("Wocheneinkauf")).single { it.text("note") == "Nudeln" }
            mealie.changeItem(noodles.id, "checked" to true)
            phone.signIn()

            assertEquals(MealieSync.Outcome.Done, phone.run())

            val items = setOf("Eier" to "true", "Milch" to "false", "Nudeln" to "true")
            assertEquals(items, phone.items(list).mapTo(mutableSetOf()) { it.note to "${it.checked}" })
            val there = mealie.items(mealie.listNamed("Wocheneinkauf"))
            assertEquals(items, there.mapTo(mutableSetOf()) { it.text("note") to it.text("checked") })
            assertEquals(3, there.size)
            assertEquals(listOf("Grillabend", "Samstag", "Wocheneinkauf"), mealie.listNames.sorted())
            assertEquals(listOf("Kohle"), mealie.itemsOf("Samstag"))
        }

    @Test
    fun `a run that waits while Mealie is disconnected connects nothing again`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            val held = mealie.hold("/api/app/about")
            val disconnecting = async(Dispatchers.IO) { phone.sync.disconnect(AfterDisconnect.KeepData) }
            until { held.waiting > 0 }
            val asked = mealie.requests.size
            val run = async(Dispatchers.IO) { phone.run() }
            withTimeoutOrNull(500.milliseconds) { run.join() }
            held.release()
            disconnecting.await()

            assertEquals(MealieSync.Outcome.Done, run.await())
            assertEquals("only the token is taken back", listOf("DELETE"), mealie.requests.drop(asked).map { it.method })
            assertEquals(emptyList<RecipeLinkState>(), phone.links.recipeLinks())
            assertEquals(listOf("Brot"), phone.names())
        }

    @Test
    fun `signed in to another Mealie after moving to a new phone, all that is on the phone stays and comes there`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot", "recipeCategory" to mealie.filed("categories", mealie.addOrganizer("categories", "Backen")))
            mealie.addList("Wocheneinkauf", "Milch")
            val phone = phone()
            phone.run()
            phone.connection.end()
            FakeMealie(version).use { other ->
                phone.sync.connect(phone.sync.find(other.url), other.email, other.password)

                assertEquals(MealieSync.Outcome.Done, phone.run())

                assertEquals(listOf("Brot"), other.recipeNames)
                assertEquals(listOf("Milch"), other.itemsOf("Wocheneinkauf"))
            }
            assertEquals(listOf("Brot"), phone.names())
            assertEquals(listOf("Backen"), phone.recipe("Brot").categories.map { it.name })
        }

    @Test
    fun `a backup replaces what is on the phone while a run waits, which then deletes nothing in Mealie`() =
        runBlocking<Unit> {
            mealie.addRecipe("Brot")
            val phone = phone()
            phone.run()
            val run = async(Dispatchers.IO, CoroutineStart.LAZY) { phone.run() }

            phone.sync.whileStopped {
                phone.recipes.delete(phone.recipe("Brot").id)
                run.start()
                withTimeoutOrNull(500.milliseconds) { run.join() }
                phone.links.forgetAll()
            }

            assertEquals(MealieSync.Outcome.Done, run.await())
            assertEquals(listOf("Brot"), mealie.recipeNames)
            assertEquals(listOf("Brot"), phone.names())
            phone.connection.end()
            phone.sync.whileStopped { phone.recipes.delete(phone.recipe("Brot").id) }
            assertEquals("it also works without a sign-in", emptyList<String>(), phone.names())
        }

    @Test
    fun `a token Mealie could not take back at disconnect is taken back when the app starts again`() =
        runBlocking<Unit> {
            val phone = phone()
            val session = phone.connection.session.value!!
            val api = MealieClientFactory("Aroma-Test") { null }.create(MealieConnection.baseUrl(mealie.url))

            suspend fun isValid() = runCatching { api.currentUser("Bearer ${session.token}") }.isSuccess
            mealie.isDown = true
            phone.sync.disconnect(AfterDisconnect.KeepData)
            mealie.isDown = false
            assertTrue(isValid())

            phone.sync.start()

            until { !isValid() }
        }

    /** While the phone waits for this answer of Mealie, someone makes a [change]. */
    private suspend fun SyncPhone.runDuring(path: String, method: String? = null, change: suspend () -> Unit) =
        coroutineScope {
            val held = mealie.hold(path, method)
            val run = async(Dispatchers.IO) { run(full = false) }
            until { held.waiting > 0 }
            change()
            held.release()
            assertEquals(MealieSync.Outcome.Done, run.await())
        }

    /** Mealie still does what it was asked for last, but the phone does not get to know. */
    private suspend fun SyncPhone.runCutShort(path: String, method: String) =
        coroutineScope {
            val held = mealie.hold(path, method)
            val run = async(Dispatchers.IO) { run() }
            until { held.waiting > 0 }
            run.cancelAndJoin()
            held.release()
            until { held.isAnswered }
        }

    private suspend fun SyncPhone.addBreadChangedOnBothSides(): String {
        val id = recipes.add(Recipe(id = "", name = "Brot", steps = steps("Kneten.")))
        run()
        val mealieId = mealieId(id)
        mealie.setPhoto(mealieId, jpeg())
        run()
        mealie.change(mealieId, "recipeInstructions" to stepsInMealie("In Mealie gebacken."))
        change(id) { it.copy(steps = steps("Auf dem Handy gebacken.")) }
        return mealieId
    }

    private fun steps(text: String) = listOf(Step(id = text, text = text))

    private fun stepsInMealie(text: String): JsonElement =
        MealieJson.parseToJsonElement("""[{"title": "", "text": "$text", "ingredientReferences": []}]""")

    private fun food(name: String) = """{"id": "$name", "name": "$name"}""".json()

    private fun linesInMealie(vararg lines: String) = JsonArray(lines.map { """{"quantity": 0.0, "note": "$it"}""".json() })

    private fun photo(mealieId: String) = "/api/media/recipes/$mealieId/images/original.webp"

    private fun FakeMealie.linesOf(id: String) = recipe(id)["recipeIngredient"].objects().map { it.text("note") }

    private fun FakeMealie.stepsOf(id: String) = recipe(id)["recipeInstructions"].objects().map { it.text("text") }

    private fun FakeMealie.itemsOf(list: String) = items(listNamed(list)).map { it.text("note").orEmpty() }

    private suspend fun SyncPhone.otherVersion(name: String): Recipe = recipe(names().single { it.startsWith("$name (other version") })

    private suspend fun SyncPhone.categories(): List<Organizer> = with(data.organizers) { organizers().first().categories }

    private suspend fun SyncPhone.aisles(list: String): List<Aisle> = shopping.list(list).first()!!.aisles

    private suspend fun SyncPhone.timesCooked(recipe: String): Int = with(data.database.recipes()) { cooked(recipe).size }

    /** Aroma 1.1 kept the space after the word. */
    private suspend fun SyncPhone.planLeftovers() =
        with(data.database.mealPlan()) {
            upsert(MealPlanEntity("leftovers", LocalDate.parse("2026-11-24"), Meal.Dinner, null, "Reste ", "", 0, 0))
        }

    private companion object {
        const val ITEMS = "/api/households/shopping/items"
    }
}
