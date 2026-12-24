package app.aroma.data.sync.mealie

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.Meal
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeQuery
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealieRecipeLink
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.testing.FakeMealie
import app.aroma.testing.PlainCipher
import app.aroma.testing.SteppingClock
import app.aroma.testing.TestApp
import app.aroma.testing.jpeg
import coil3.disk.DiskCache
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Aroma 1.1 only kept copies of what Mealie answered. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class MealieLegacyImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = SteppingClock()
    private val photos = PhotoStore(File(context.filesDir, "photos"))
    private val oldPhotos = File(context.cacheDir, "images")
    private val dataStore = PreferenceDataStoreFactory.create { File(context.filesDir, "settings-${UUID.randomUUID()}.preferences_pb") }
    private val sessions = SessionStore(dataStore, PlainCipher)
    private val recipes by lazy { RecipeRepository(database, clock) }
    private lateinit var database: AromaDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(AromaDatabase.NAME)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(AromaDatabase.NAME), null).use { db ->
            Version1.forEach(db::execSQL)
            fill(db)
            db.version = 1
        }
        database = AromaDatabase.open(context)
    }

    @After
    fun tearDown() {
        database.close()
        context.deleteDatabase(AromaDatabase.NAME)
        runBlocking { photos.clear() }
        oldPhotos.deleteRecursively()
    }

    private fun legacy() = MealieLegacyImport(database, recipes, photos, sessions, oldPhotos, clock)

    private suspend fun link(mealieId: String): MealieRecipeLink = checkNotNull(database.mealie().recipeLinkOf(mealieId))

    private fun tables(): Set<String> =
        database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    @Test
    fun `everything 1_1 kept becomes the phone's own, linked to Mealie, and the copies go`() =
        runBlocking {
            assertFalse("recipe_summary" in tables())
            val lists = checkNotNull(legacy().run())

            val soup = checkNotNull(recipes.get(link("r-soup").localId))
            assertEquals("Linsensuppe", soup.name)
            assertEquals(listOf("200 g rote Linsen"), soup.ingredients.map { it.note })
            assertEquals(listOf("Linsen kochen."), soup.steps.map { it.text })
            assertEquals(4.0, soup.rating)
            assertTrue(soup.isFavorite)
            assertEquals(Instant.parse("2026-01-02T00:00:00Z"), soup.createdAt)
            assertEquals(Instant.parse("2026-11-20T18:00:00Z"), soup.lastCooked)
            assertEquals(listOf("Suppen"), soup.categories.map { it.name })
            assertEquals(listOf("Schnell"), soup.tags.map { it.name })
            assertTrue(link("r-soup").complete)

            // Of this one 1.1 only had what its lists show, until the sync loads the rest.
            assertEquals("Apfelkuchen", recipes.get(link("r-cake").localId)?.name)
            assertFalse(link("r-cake").complete)

            val book = CookbookRepository(database, clock).cookbooks().first().single()
            val soups =
                OrganizerRepository(database, clock)
                    .organizers()
                    .first()
                    .categories
                    .single()
            assertEquals("Suppen", book.name)
            val rule = CookbookRule.Filed(listOf(FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, listOf(soups.id))))
            assertEquals(rule, book.rule)

            val planned = MealPlanRepository(database, recipes, clock).read(MONDAY, 7)
            assertEquals(listOf(Triple(MONDAY, Meal.Dinner, soup.id)), planned.map { Triple(it.date, it.meal, it.recipe?.id) })
            val shopping = ShoppingRepository(database, { "Einkaufsliste" }, { emptyList() }, clock)
            val listId = checkNotNull(lists["l-weekly"])
            val list = checkNotNull(shopping.list(listId).first())
            assertEquals("Wocheneinkauf", list.name)
            assertEquals(listOf("Obst & Gemüse", "Milchprodukte"), list.aisles.map { it.name })
            assertEquals(listOf("Milch" to "Milchprodukte", "Äpfel" to "Obst & Gemüse"), list.items.map { it.note to it.aisle?.name })
            assertEquals(listOf(true, false), list.items.map { it.checked })
            assertEquals(list.aisles.single { it.name == "Obst & Gemüse" }.id, database.shopping().rememberedAisle("äpfel"))
            assertEquals(listOf("update"), database.mealie().queued().map { it.kind })

            assertTrue(tables().none { it.startsWith("legacy_") })
            assertNull(legacy().run())
        }

    @Test
    fun `photos 1_1 had loaded are copied, also if the app was closed before that`() =
        runBlocking {
            legacy().run()
            sessions.save(session("https://mealie.example"))
            val cache = DiskCache.Builder().directory(oldPhotos.toOkioPath()).build()
            val loaded =
                checkNotNull(cache.openEditor("https://mealie.example/api/media/recipes/r-soup/images/min-original.webp?version=abcd"))
            FileSystem.SYSTEM.write(loaded.metadata) {}
            FileSystem.SYSTEM.write(loaded.data) { write(jpeg()) }
            loaded.commit()
            cache.shutdown()

            assertTrue(legacy().copyPhotos())

            val photo = checkNotNull(recipes.get(link("r-soup").localId)?.photo)
            assertTrue(PhotoSize.entries.all { photos.has(photo, it) })
            assertFalse(oldPhotos.exists())
            assertFalse(legacy().copyPhotos())
        }

    private fun session(address: String, token: String = "", userId: String = "") =
        Session(serverUrl = address, token = token, userId = userId, username = "admin", serverVersion = "3.32.0")

    @Test
    fun `after the update the phone is still connected, sends what waited, and the first sync makes nothing twice`() =
        runBlocking<Unit> {
            FakeMealie().use { mealie ->
                mealie.addOrganizer("categories", "Suppen", id = "c-soup")
                mealie.addOrganizer("tags", "Schnell", id = "t-quick")
                mealie.addRecipe(
                    "Linsensuppe",
                    "recipeCategory" to mealie.filed("categories", "c-soup"),
                    "tags" to mealie.filed("tags", "t-quick"),
                    "image" to "abcd",
                    "recipeIngredient" to MealieJson.parseToJsonElement("""[{"note":"200 g rote Linsen","referenceId":"i1"}]"""),
                    "recipeInstructions" to MealieJson.parseToJsonElement("""[{"id":"s1","title":"","text":"Linsen kochen."}]"""),
                    id = "r-soup",
                )
                mealie.rate("r-soup", 4.0, favorite = true)
                mealie.addRecipe(
                    "Apfelkuchen",
                    "recipeInstructions" to MealieJson.parseToJsonElement("""[{"id":"s2","title":"","text":"Backen."}]"""),
                    id = "r-cake",
                )
                mealie.addCookbook("Suppen", """recipe_category.id IN ["c-soup"]""", id = "b-soups")
                mealie.plan(MONDAY.toString(), "dinner", "r-soup", id = 7)
                mealie.addLabel("Obst & Gemüse", id = "lb-produce")
                mealie.addLabel("Milchprodukte", id = "lb-dairy")
                mealie.addList(
                    "Wocheneinkauf",
                    "l-weekly",
                    noteOf = mapOf("i-milk" to "Milch", "i-apples" to "Äpfel"),
                    labelOf = mapOf("i-milk" to "lb-dairy", "i-apples" to "lb-produce"),
                )
                sessions.save(session(mealie.url, mealie.token(), mealie.userId))
                legacy().run()
                val before = recipes.get(link("r-soup").localId)
                val cookbooks = CookbookRepository(database, clock)
                val book = cookbooks.cookbooks().first().single()

                val connection = MealieConnection(sessions, "Aroma-Test", "Test")
                val sync =
                    MealieSync(context, connection, dataStore, database, recipes, photos, SyncWords(context::getResources), this, clock)
                connection.restore()
                assertNotNull("still connected after the update", connection.session.value)

                assertEquals(MealieSync.Outcome.Done, sync.run(full = true))

                assertEquals(listOf("Apfelkuchen", "Linsensuppe"), mealie.recipeNames.sorted())
                assertEquals(listOf("Suppen"), mealie.organizerNames("categories"))
                assertEquals(listOf("Suppen"), mealie.cookbookNames)
                assertEquals(1, mealie.planned.size)
                assertEquals(listOf("Wocheneinkauf"), mealie.listNames)
                assertEquals(listOf("Milch", "Äpfel"), mealie.items("l-weekly").map { it["note"].toString().trim('"') })
                assertEquals(listOf("Obst & Gemüse", "Milchprodukte"), mealie.labelNames)
                assertEquals(listOf("true", "false"), mealie.items("l-weekly").map { it.text("checked") })
                assertTrue("what waited went", database.mealie().queued().isEmpty())
                val shopping = ShoppingRepository(database, { "" }, { emptyList() }, clock)
                val list = shopping.lists().first().single()
                assertEquals(
                    listOf(true, false),
                    shopping
                        .list(list.id)
                        .first()!!
                        .items
                        .map { it.checked },
                )
                assertEquals(book, cookbooks.cookbooks().first().single())
                val soup = recipes.get(link("r-soup").localId)
                assertEquals(before?.copy(lastCooked = null), soup?.copy(lastCooked = null))
                assertEquals(2, recipes.read(RecipeQuery()).size)
                val cake = recipes.get(link("r-cake").localId)
                assertEquals("the recipe 1.1 had only listed comes whole", listOf("Backen."), cake!!.steps.map { it.text })
                assertTrue(database.mealie().recipeLinks().all { it.complete })
                connection.end()
            }
        }

    /** One recipe is whole and one only listed. The milk was ticked off without a connection. */
    private fun fill(db: SQLiteDatabase) {
        fun cache(key: String, json: String) {
            db.execSQL("INSERT INTO cache (`key`, json, cachedAt) VALUES (?, ?, 0)", arrayOf<Any>(key, json))
        }

        fun listed(id: String, name: String, addedOn: String, times: String) {
            val slug = name.lowercase()
            val json = """{"id":"$id","slug":"$slug","name":"$name","dateAdded":"$addedOn",$times}"""
            db.execSQL(
                "INSERT INTO recipe_summary (id, slug, name, json, addedOn) VALUES (?, ?, ?, ?, ?)",
                arrayOf(id, slug, name, json, addedOn),
            )
        }

        val soups = """{"id":"c-soup","name":"Suppen","slug":"suppen"}"""
        val quick = """{"id":"t-quick","name":"Schnell","slug":"schnell"}"""
        val soup =
            """{"id":"r-soup","slug":"linsensuppe","name":"Linsensuppe","image":"abcd","recipeCategory":[$soups],"tags":[$quick],""" +
                """"recipeIngredient":[{"note":"200 g rote Linsen","referenceId":"i1"}],""" +
                """"recipeInstructions":[{"id":"s1","text":"Linsen kochen."}],""" +
                """"updatedAt":"2026-03-04T10:00:00"}"""
        db.execSQL("INSERT INTO recipe_detail (slug, id, json, cachedAt) VALUES ('linsensuppe', 'r-soup', ?, 0)", arrayOf<Any>(soup))
        listed("r-soup", "Linsensuppe", "2026-01-02", """"lastMade":"2026-11-20T18:00:00","updatedAt":"2026-03-04T10:00:00"""")
        listed("r-cake", "Apfelkuchen", "2026-02-03", """"updatedAt":"2026-02-03T09:00:00"""")
        cache("organizers", """{"categories":[$soups],"tags":[$quick]}""")
        cache("ratings", """[{"recipeId":"r-soup","rating":4.0,"isFavorite":true}]""")
        cache(
            "cookbook-covers",
            """[{"cookbook":{"id":"b-soups","name":"Suppen","queryFilterString":"recipe_category.id IN [\"c-soup\"]",""" +
                """"queryFilter":{"parts":[""" +
                """{"attributeName":"recipe_category.id","relationalOperator":"IN","value":["c-soup"]}]}},"recipeCount":1}]""",
        )
        val sunday = MONDAY.plusDays(6)
        cache(
            "mealplan:$MONDAY:$sunday",
            """{"start":"$MONDAY","end":"$sunday","entries":[{"id":7,"date":"$MONDAY","entryType":"dinner","recipeId":"r-soup"}]}""",
        )
        val produce = """{"id":"lb-produce","name":"Obst & Gemüse"}"""
        val dairy = """{"id":"lb-dairy","name":"Milchprodukte"}"""
        cache("shopping:lists", """[{"id":"l-weekly","name":"Wocheneinkauf"}]""")
        cache(
            "shopping:list:l-weekly",
            """{"id":"l-weekly","name":"Wocheneinkauf","labelSettings":[{"labelId":"lb-produce","position":0,"label":$produce},""" +
                """{"labelId":"lb-dairy","position":1,"label":$dairy}],"listItems":[""" +
                """{"id":"i-milk","note":"Milch","checked":true,"position":0,"label":$dairy},""" +
                """{"id":"i-apples","note":"Äpfel","checked":false,"position":1,"label":$produce}]}""",
        )
        cache("shopping:aisles", """{"äpfel":"lb-produce"}""")
        cache("pantry-index", "x".repeat(MORE_THAN_ANDROID_READS))
        val milk =
            """{"id":"i-milk","shoppingListId":"l-weekly","note":"Milch","checked":true,"position":0,""" +
                """"labelId":"lb-dairy","label":$dairy}"""
        db.execSQL(
            "INSERT INTO pending_change (listId, itemId, kind, payload, createdAt) VALUES ('l-weekly', 'i-milk', 'update', ?, 0)",
            arrayOf<Any>(milk),
        )
    }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 11, 23)

        /** Android reads no row of more than 2 MB. */
        const val MORE_THAN_ANDROID_READS = 3_000_000

        val Version1 =
            listOf(
                "CREATE TABLE `recipe_summary` (`id` TEXT NOT NULL, `slug` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`json` TEXT NOT NULL, `addedOn` TEXT NOT NULL, PRIMARY KEY(`id`))",
                "CREATE TABLE `recipe_detail` (`slug` TEXT NOT NULL, `id` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                    "`cachedAt` INTEGER NOT NULL, PRIMARY KEY(`slug`))",
                "CREATE TABLE `cache` (`key` TEXT NOT NULL, `json` TEXT NOT NULL, `cachedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
                "CREATE TABLE `pending_change` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `listId` TEXT NOT NULL, " +
                    "`itemId` TEXT NOT NULL, `kind` TEXT NOT NULL, `payload` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
            )
    }
}
