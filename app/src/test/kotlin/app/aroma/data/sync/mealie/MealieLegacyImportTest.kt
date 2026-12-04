package app.aroma.data.sync.mealie

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.FilingCondition
import app.aroma.core.model.MealType
import app.aroma.core.model.OrganizerKind
import app.aroma.data.local.AromaDatabase
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.CookbookRepository
import app.aroma.data.repository.MealPlanRepository
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.repository.ShoppingRepository
import app.aroma.testing.SteppingClock
import app.aroma.testing.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/**
 * The update from Aroma 1.1, whose database only kept copies of Mealie's answers: the database
 * becomes the current one, and what 1.1 kept becomes the phone's own data, linked to Mealie.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class MealieLegacyImportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = SteppingClock()
    private val photoFolder = File(context.filesDir, "photos")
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
        photoFolder.deleteRecursively()
    }

    private fun legacy() = MealieLegacyImport(database, PhotoStore(photoFolder), File(context.cacheDir, "images"), clock)

    private fun tables(): Set<String> =
        database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    @Test
    fun `the migration keeps 1_1's copies aside under new names, beside the new tables, which Room finds as it expects them`() {
        val names = tables()

        assertTrue(names.containsAll(listOf("legacy_recipe_summary", "legacy_recipe_detail", "legacy_cache", "legacy_pending_change")))
        assertTrue(names.containsAll(listOf("recipe", "ingredient", "shopping_item", "mealie_recipe", "mealie_queue")))
        assertFalse("recipe_summary" in names)
    }

    @Test
    fun `everything 1_1 kept becomes the phone's own, linked to Mealie, and the copies go`() =
        runBlocking {
            val result = checkNotNull(legacy().run())
            val recipes = RecipeRepository(database, clock)

            // The recipe 1.1 had whole comes whole, with the user's rating, saving and last cooking.
            val soupId =
                database
                    .mealie()
                    .recipeLinks()
                    .single { it.mealieId == "r-soup" }
                    .localId
            val soup = checkNotNull(recipes.get(soupId))
            assertEquals("Linsensuppe", soup.name)
            assertEquals(listOf("200 g rote Linsen"), soup.ingredients.map { it.note })
            assertEquals(listOf("Linsen kochen."), soup.steps.map { it.text })
            assertEquals(4.0, soup.rating)
            assertTrue(soup.isFavorite)
            assertEquals(listOf("Suppen"), soup.categories.map { it.name })
            assertEquals(listOf("Schnell"), soup.tags.map { it.name })
            assertTrue(
                database
                    .mealie()
                    .recipeLinks()
                    .single { it.localId == soupId }
                    .complete,
            )

            // One 1.1 only listed comes as listed, until a sync brings it whole.
            val cake =
                recipes
                    .read(
                        app.aroma.core.model
                            .RecipeQuery(),
                    ).single { it.name == "Apfelkuchen" }
            assertFalse(
                database
                    .mealie()
                    .recipeLinks()
                    .single { it.localId == cake.id }
                    .complete,
            )

            // The cookbook keeps its rule, on the phone's categories.
            val book = CookbookRepository(database, recipes, clock).cookbooks().first().single()
            val soups =
                OrganizerRepository(database, clock)
                    .organizers()
                    .first()
                    .categories
                    .single()
            assertEquals("Suppen", book.name)
            val rule = CookbookRule.Filed(listOf(FilingCondition(OrganizerKind.Category, FilingCondition.Match.AnyOf, listOf(soups.id))))
            assertEquals(rule, book.rule)

            // The plan, the lists with their aisles and items, where things were filed, and what was still to send.
            val planned = MealPlanRepository(database, recipes, clock).read(MONDAY, 7)
            assertEquals(listOf(Triple(MONDAY, MealType.Dinner, soupId)), planned.map { Triple(it.date, it.type, it.recipe?.id) })
            val shopping = ShoppingRepository(database, { "Einkaufsliste" }, { emptyList() }, clock)
            val listId = checkNotNull(result.lists["l-weekly"])
            val list = checkNotNull(shopping.list(listId).first())
            assertEquals("Wocheneinkauf", list.name)
            assertEquals(listOf("Obst & Gemüse", "Milchprodukte"), list.aisles.map { it.name })
            assertEquals(listOf("Milch" to "Milchprodukte", "Äpfel" to "Obst & Gemüse"), list.items.map { it.note to it.aisle?.name })
            assertEquals(listOf(true, false), list.items.map { it.checked })
            assertEquals(list.aisles.single { it.name == "Obst & Gemüse" }.id, database.shopping().rememberedAisle("äpfel"))
            assertEquals(listOf("check"), database.mealie().queued().map { it.kind })

            // The copies are gone; the import is done for good.
            assertTrue(tables().none { it.startsWith("legacy_") })
            assertNull(legacy().run())
        }

    /** What Aroma 1.1 kept: two recipes, one whole and one listed, a cookbook, a plan, a list and a change still to send. */
    private fun fill(db: SQLiteDatabase) {
        fun cache(key: String, json: String) {
            db.execSQL("INSERT INTO cache (`key`, json, cachedAt) VALUES (?, ?, 0)", arrayOf<Any>(key, json))
        }

        val soups = """{"id":"c-soup","name":"Suppen","slug":"suppen"}"""
        val quick = """{"id":"t-quick","name":"Schnell","slug":"schnell"}"""
        val soup =
            """{"id":"r-soup","slug":"linsensuppe","name":"Linsensuppe","recipeCategory":[$soups],"tags":[$quick],""" +
                """"recipeIngredient":[{"note":"200 g rote Linsen","referenceId":"i1"}],""" +
                """"recipeInstructions":[{"id":"s1","text":"Linsen kochen."}],""" +
                """"dateAdded":"2026-01-02","updatedAt":"2026-03-04T10:00:00"}"""
        db.execSQL("INSERT INTO recipe_detail (slug, id, json, cachedAt) VALUES ('linsensuppe', 'r-soup', ?, 0)", arrayOf<Any>(soup))
        val cake = """{"id":"r-cake","slug":"apfelkuchen","name":"Apfelkuchen","dateAdded":"2026-02-03"}"""
        db.execSQL(
            "INSERT INTO recipe_summary (id, slug, name, json, addedOn) VALUES ('r-cake', 'apfelkuchen', 'Apfelkuchen', ?, '2026-02-03')",
            arrayOf<Any>(cake),
        )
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
        db.execSQL("INSERT INTO pending_change (listId, itemId, kind, payload, createdAt) VALUES ('l-weekly', 'i-milk', 'check', '{}', 0)")
    }

    private companion object {
        val MONDAY: LocalDate = LocalDate.of(2026, 11, 23)

        /** Aroma 1.1's tables, as its schema made them. */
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
