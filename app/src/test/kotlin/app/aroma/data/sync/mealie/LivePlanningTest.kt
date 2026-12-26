package app.aroma.data.sync.mealie

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.ServerReading
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.Backups
import app.aroma.data.local.MealieKind
import app.aroma.data.settings.SettingsRepository
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import app.aroma.testing.jpeg
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

class LivePlanningTest : LiveMealie() {
    @Test
    fun `a shopping list goes both ways, and the phone takes Mealie's list as it is`() =
        runBlocking<Unit> {
            val phone = phone()
            val api = phone.api
            val shopping = phone.shopping
            val name = unique("Live Wocheneinkauf")
            val listId = shopping.createList(name)
            shopping.add(listId, listOf("Milch", "2 Eier"))
            val aisle = shopping.createAisle(unique("Live Kühlregal"))
            shopping.editItem(listId, phone.items(listId).single { it.note == "Milch" }.id, null, aisle)
            val before = api.labels().items.map { it.id }
            afterwards { mealie ->
                val new = mealie.labels().items.filter { it.id !in before }
                new.filter { it.text("name") in LocalData.AISLES + aisle.name }.forEach { mealie.deleteLabel(it.id) }
            }

            phone.run()

            val mealieList = phone.links.link(MealieKind.List, listId)!!.mealieId
            afterwards { it.deleteShoppingList(mealieList) }
            val server = api.shoppingList(mealieList)
            assertEquals(name, server.text("name"))
            val there = server["listItems"].objects().associateBy { it.text("note") }
            assertEquals(setOf("Milch", "2 Eier"), there.keys)
            assertEquals(aisle.name, (there.getValue("Milch")["label"] as JsonObject).text("name"))

            val eggs = there.getValue("2 Eier")
            api.updateShoppingItem(eggs.id, JsonObject(eggs + ("checked" to JsonPrimitive(true))))
            api.createShoppingItem(
                buildJsonObject {
                    put("shoppingListId", mealieList)
                    put("note", "Brot")
                    put("quantity", 0)
                },
            )
            phone.run(full = false)
            assertEquals(setOf("Milch", "2 Eier", "Brot"), phone.items(listId).map { it.note }.toSet())
            assertTrue(phone.items(listId).single { it.note == "2 Eier" }.checked)

            shopping.delete(listId, phone.items(listId).single { it.note == "Milch" }.id)
            shopping.renameList(listId, "$name!")
            phone.run(full = false)
            val changed = api.shoppingList(mealieList)
            assertEquals("$name!", changed.text("name"))
            assertEquals(setOf("2 Eier", "Brot"), changed["listItems"].objects().map { it.text("note") }.toSet())
        }

    @Test
    fun `the plan and cookbooks go both ways`() =
        runBlocking<Unit> {
            val phone = phone()
            val api = phone.api
            val categoryName = unique("Live Eintopf")
            val tagName = unique("Live Herbst")
            val bookName = unique("Live Eintöpfe")
            val leftovers = unique("Live Reste")
            val tomorrow = LocalDate.now().plusDays(1)
            val recipe = phone.recipes.add(Recipe(id = "", name = unique("Live Gulasch"), categories = listOf(Organizer.new(categoryName))))
            val (category) = phone.recipes.get(recipe)!!.categories
            phone.data.mealPlans.add(tomorrow, Meal.Dinner, recipe)
            phone.data.mealPlans.add(tomorrow.plusDays(1), Meal.Lunch, null, title = leftovers, note = "vom Vortag")
            phone.data.cookbooks.create(bookName, "Warm", FilingChoice(categoryIds = listOf(category.id)))

            phone.run()

            val mealieRecipe = phone.mealieId(recipe)
            removeRecipe(mealieRecipe)
            removeOrganizer("categories", categoryName)
            removeOrganizer("tags", tagName)
            val plan = api.mealPlans(tomorrow.toString(), tomorrow.plusDays(2).toString()).items
            val dinner = plan.single { it.text("recipeId") == mealieRecipe }
            val lunch = plan.single { it.text("title") == leftovers }
            for (meal in listOf(dinner, lunch)) afterwards { it.deleteMealPlanEntry(meal.id.toInt()) }
            assertEquals(tomorrow.toString() to "dinner", dinner.text("date") to dinner.text("entryType"))
            assertEquals("vom Vortag" to "lunch", lunch.text("text") to lunch.text("entryType"))
            val book = api.cookbooks().items.single { it.text("name") == bookName }
            afterwards { it.deleteCookbook(book.id) }
            assertEquals(listOf(mealieRecipe), api.recipes(1, PAGE, cookbook = book.id).items.map { it.id })

            val tag = api.createOrganizer("tags", NameDto(tagName))
            val autumn =
                api.createCookbook(
                    buildJsonObject {
                        put("name", "$bookName Herbst")
                        put("queryFilterString", """tags.id IN ["${tag.id}"]""")
                        put("public", false)
                    },
                )
            afterwards { it.deleteCookbook(autumn.id) }
            val meal =
                api.createMealPlanEntry(
                    buildJsonObject {
                        put("date", "${tomorrow.plusDays(2)}")
                        put("entryType", "breakfast")
                        put("recipeId", mealieRecipe)
                    },
                )
            afterwards { it.deleteMealPlanEntry(meal.id.toInt()) }
            phone.run()
            val rule = phone.cookbooks().single { it.name == "$bookName Herbst" }.rule as CookbookRule.Filed
            assertEquals(OrganizerKind.Tag, rule.conditions.single().kind)
            val meals = phone.data.mealPlans.read(tomorrow, 3)
            assertTrue(meals.any { it.date == tomorrow.plusDays(2) && it.meal == Meal.Breakfast && it.recipe?.id == recipe })
        }

    @Test
    fun `an Aroma backup is what Mealie imports as Nextcloud Cookbook`() =
        runBlocking<Unit> {
            val phone = phone()
            val name = unique("Live Apfelstrudel")
            phone.recipes.add(Recipe(id = "", name = name, description = "Mit Zimt.", photo = phone.data.photos.save(jpeg())))
            val store = PreferenceDataStoreFactory.create { File(folder.root, "backup.preferences_pb") }
            val backups =
                Backups(
                    phone.data.database,
                    phone.recipes,
                    phone.data.photos,
                    SettingsRepository(store),
                    AiSettings(store, PlainCipher, flowOf(ServerReading())),
                    BackupLog(store),
                    "1.2.0",
                    phone.data.clock,
                    withoutSync = { it() },
                )
            val zip = ByteArrayOutputStream().also { backups.export(it) }.toByteArray()
            val body =
                MultipartBody
                    .Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("migration_type", "nextcloud")
                    .addFormDataPart("archive", "aroma-backup.zip", zip.toRequestBody("application/zip".toMediaType()))
                    .build()
            val request =
                Request
                    .Builder()
                    .url("$url/api/groups/migrations")
                    .header("Authorization", "Bearer ${phone.connection.credentials()!!.token}")
                    .post(body)
                    .build()

            OkHttpClient().newCall(request).execute().use { assertTrue(it.body.string(), it.isSuccessful) }

            val made = phone.api.recipes(1, PAGE, orderBy = "created_at").items
            val imported = made.single { it.name.startsWith(name) }
            removeRecipe(imported.id)
            val recipe = phone.api.recipeJson(imported.id)
            assertEquals("Mit Zimt.", recipe.text("description"))
            assertNotNull(recipe.text("image"))
        }

    private companion object {
        const val PAGE = 100
    }
}
