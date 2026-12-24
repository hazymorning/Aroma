package app.aroma.data.sync.mealie

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingChoice
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiSettings
import app.aroma.data.backup.BackupLog
import app.aroma.data.backup.Backups
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.ai.ServerReading
import app.aroma.testing.PlainCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.LocalDate

/** Live sync of shopping lists with aisles, the meal plan and cookbooks, plus a backup Mealie can read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LivePlanningTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val phones = mutableListOf<SyncPhone>()
    private val made = mutableListOf<suspend (MealieApi) -> Unit>()

    @Before
    fun setUp() = LiveMealie.assumeConfigured()

    @After
    fun tearDown() {
        val api = phones.firstOrNull()?.api
        if (api != null) runBlocking { made.reversed().forEach { remove -> runCatching { remove(api) } } }
        phones.forEach { it.close() }
        scope.cancel()
    }

    private fun phone(): SyncPhone =
        SyncPhone("phone${phones.size}", folder.root, scope, Clock.systemUTC()).also {
            it.signIn(LiveMealie.host, LiveMealie.user, LiveMealie.password)
            phones += it
        }

    @Test
    fun `a shopping list goes both ways, and the phone takes Mealie's list as it is`() {
        val phone = phone()
        val name = LiveMealie.unique("Live Wocheneinkauf")
        val aisleName = LiveMealie.unique("Live Kühlregal")
        val listId =
            runBlocking {
                val list = phone.data.shopping.createList(name)
                phone.data.shopping.add(list, listOf("Milch"))
                phone.data.shopping.add(list, listOf("2 Eier"))
                val aisle = phone.data.shopping.createAisle(aisleName)
                val milk =
                    phone.data.shopping
                        .list(list)
                        .first()!!
                        .items
                        .single { it.note == "Milch" }
                phone.data.shopping.editItem(list, milk.id, null, aisle)
                list
            }

        phone.run()

        val mealieList =
            runBlocking {
                phone.data.database
                    .mealie()
                    .link(MealieKind.List, listId)!!
                    .mealieId
            }
        made += { api -> api.deleteShoppingList(mealieList) }
        made += { api ->
            api
                .labels()
                .items
                .filter { it.text("name") == aisleName }
                .forEach { api.deleteLabel(it.text("id")!!) }
        }
        var server = runBlocking { phone.api.shoppingList(mealieList) }
        assertEquals(name, server.text("name"))
        val items = server["listItems"].objects()
        assertEquals(setOf("Milch", "2 Eier"), items.mapTo(mutableSetOf()) { it.text("note") })
        val milkOnMealie = items.single { it.text("note") == "Milch" }
        assertEquals(aisleName, (milkOnMealie["label"] as JsonObject).text("name"))

        // Checked off and added in Mealie: the phone gets both.
        runBlocking {
            val eggs = items.single { it.text("note") == "2 Eier" }
            phone.api.updateShoppingItem(eggs.text("id")!!, JsonObject(eggs + ("checked" to JsonPrimitive(true))))
            phone.api.createShoppingItem(
                buildJsonObject {
                    put("shoppingListId", mealieList)
                    put("note", "Brot")
                    put("quantity", 0)
                },
            )
        }
        phone.run(full = false)
        val onPhone =
            runBlocking {
                phone.data.shopping
                    .list(listId)
                    .first()!!
                    .items
            }
        assertEquals(setOf("Milch", "2 Eier", "Brot"), onPhone.mapTo(mutableSetOf()) { it.note })
        assertTrue(onPhone.single { it.note == "2 Eier" }.checked)

        // Removed and renamed on the phone: Mealie follows.
        runBlocking {
            phone.data.shopping.delete(listId, onPhone.single { it.note == "Milch" }.id)
            phone.data.shopping.renameList(listId, "$name!")
        }
        phone.run(full = false)
        server = runBlocking { phone.api.shoppingList(mealieList) }
        assertEquals("$name!", server.text("name"))
        assertEquals(setOf("2 Eier", "Brot"), server["listItems"].objects().mapTo(mutableSetOf()) { it.text("note") })
    }

    @Test
    fun `the plan and cookbooks go both ways`() {
        val phone = phone()
        val recipeName = LiveMealie.unique("Live Gulasch")
        val categoryName = LiveMealie.unique("Live Eintopf")
        val tagName = LiveMealie.unique("Live Herbst")
        val bookName = LiveMealie.unique("Live Eintöpfe")
        val tomorrow = LocalDate.now().plusDays(1)
        val recipeId =
            runBlocking {
                val id = phone.data.recipes.add(Recipe(id = "", name = recipeName, categories = listOf(Organizer.new(categoryName))))
                val category =
                    phone.data.recipes
                        .get(id)!!
                        .categories
                        .single()
                phone.data.mealPlans.add(tomorrow, Meal.Dinner, id)
                phone.data.mealPlans.add(tomorrow.plusDays(1), Meal.Lunch, null, title = "Reste", note = "vom Vortag")
                phone.data.cookbooks.create(bookName, "Warm", FilingChoice(categoryIds = listOf(category.id)))
                id
            }

        phone.run()

        val mealieRecipe =
            runBlocking {
                phone.data.database
                    .mealie()
                    .recipeLink(recipeId)!!
                    .mealieId
            }
        made += { api -> api.deleteRecipe(mealieRecipe) }
        made +=
            { api ->
                api
                    .organizers(
                        "categories",
                    ).items
                    .filter { it.text("name") == categoryName }
                    .forEach { api.deleteOrganizer("categories", it.text("id")!!) }
            }
        made +=
            { api ->
                api
                    .organizers("tags")
                    .items
                    .filter { it.text("name") == tagName }
                    .forEach { api.deleteOrganizer("tags", it.text("id")!!) }
            }
        val plan = runBlocking { phone.api.mealPlans(tomorrow.toString(), tomorrow.plusDays(2).toString()).items }
        plan.forEach { entry -> made += { api -> api.deleteMealPlanEntry(entry.text("id")!!.toInt()) } }
        assertTrue(
            plan.any {
                it.text("recipeId") == mealieRecipe && it.text("date") == tomorrow.toString() &&
                    it.text("entryType") == "dinner"
            },
        )
        assertTrue(plan.any { it.text("title") == "Reste" && it.text("text") == "vom Vortag" && it.text("entryType") == "lunch" })
        val book =
            runBlocking {
                phone.api
                    .cookbooks()
                    .items
                    .single { it.text("name") == bookName }
            }
        made += { api -> api.deleteCookbook(book.text("id")!!) }
        val held = runBlocking { phone.api.recipes(1, PAGE, cookbook = book.text("id")) }.items.map { it.id }
        assertEquals(listOf(mealieRecipe), held)

        // Created in Mealie: a tag cookbook and a meal of the recipe.
        val tag = runBlocking { phone.api.createOrganizer("tags", CreateOrganizerDto(tagName)) }
        runBlocking {
            val filter = """tags.id IN ["${tag.text("id")}"]"""
            val other =
                phone.api.createCookbook(
                    buildJsonObject {
                        put("name", "$bookName Herbst")
                        put("queryFilterString", filter)
                        put("public", false)
                    },
                )
            made += { api -> api.deleteCookbook(other.text("id")!!) }
            val meal = phone.api.createMealPlanEntry(CreateMealPlanDto(tomorrow.plusDays(2).toString(), "breakfast", "", "", mealieRecipe))
            made += { api -> api.deleteMealPlanEntry(meal.text("id")!!.toInt()) }
        }
        phone.run()
        val books =
            runBlocking {
                phone.data.cookbooks
                    .cookbooks()
                    .first()
            }
        val autumn = books.single { it.name == "$bookName Herbst" }
        val rule = autumn.rule as CookbookRule.Filed
        assertEquals(OrganizerKind.Tag, rule.conditions.single().kind)
        val meals = runBlocking { phone.data.mealPlans.read(tomorrow, 3) }
        assertTrue(meals.any { it.date == tomorrow.plusDays(2) && it.meal == Meal.Breakfast && it.recipe?.id == recipeId })
    }

    @Test
    fun `an Aroma backup is what Mealie imports as Nextcloud Cookbook`() {
        val phone = phone()
        val name = LiveMealie.unique("Live Apfelstrudel")
        runBlocking {
            val photo = phone.data.photos.save(LiveMealie.jpeg(PHOTO_COLOR))
            phone.data.recipes.add(Recipe(id = "", name = name, description = "Mit Zimt.", photo = photo))
        }
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "backup.preferences_pb") }
        val backups =
            Backups(
                phone.data.database,
                phone.data.recipes,
                phone.data.photos,
                SettingsRepository(store),
                AiSettings(store, PlainCipher, flowOf(ServerReading())),
                BackupLog(store),
                "1.2.0",
                phone.data.clock,
            )
        val zip = ByteArrayOutputStream().also { runBlocking { backups.export(it) } }.toByteArray()

        val token = phone.connection.credentials()!!.token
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
                .url("${LiveMealie.url}/api/groups/migrations")
                .header("Authorization", "Bearer $token")
                .post(body)
                .build()
        OkHttpClient().newCall(request).execute().use { assertTrue(it.body.string(), it.isSuccessful) }

        val imported =
            runBlocking {
                phone.api.recipes(
                    1,
                    PAGE,
                    orderBy = "created_at",
                    orderDirection = "desc",
                )
            }.items.firstOrNull { it.name == name }
        assertNotNull("Mealie took the recipe from the backup", imported)
        made += { api -> api.deleteRecipe(imported!!.id) }
        val recipe = runBlocking { phone.api.recipeJson(imported!!.id) }
        assertEquals("Mit Zimt.", recipe.text("description"))
        assertNotNull("and its photo", recipe.text("image"))
        assertEquals(
            "only the recipes, nothing of Aroma's other data",
            1,
            runBlocking {
                phone.api.recipes(1, PAGE)
            }.items.count { it.name.startsWith(name) },
        )
    }

    private companion object {
        const val PAGE = 100
        const val PHOTO_COLOR = 0xFF7A9E5B.toInt()
    }
}
