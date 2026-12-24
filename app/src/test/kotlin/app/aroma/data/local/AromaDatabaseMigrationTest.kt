package app.aroma.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.mealie.MealieCatalogEntry
import app.aroma.data.sync.mealie.MealieLegacyImport
import app.aroma.data.sync.mealie.MealieSyncPass
import app.aroma.data.sync.mealie.MissingCatalogLink
import app.aroma.testing.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(application = TestApp::class)
class AromaDatabaseMigrationTest(private val oldVersion: Int) {
    @Test
    fun `opening an existing database upgrades to schema 7 and keeps complete and incomplete recipes and links`() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            createOldDatabase(context)
            val database = AromaDatabase.open(context)
            try {
                val opened = database.openHelper.writableDatabase
                if (oldVersion == 1) {
                    // AppContainer imports the old cache after Room opens the database.
                    MealieLegacyImport(database, PhotoStore(context.filesDir.resolve("photos")), context.cacheDir.resolve("images")).run()
                }

                val recipes = RecipeRepository(database, java.time.Clock.systemUTC())
                val mealie = database.mealie()
                val soupLink = checkNotNull(mealie.recipeLinkOf("r-soup"))
                val cakeLink = checkNotNull(mealie.recipeLinkOf("r-cake"))
                val soup = checkNotNull(recipes.get(soupLink.localId))
                val cake = checkNotNull(recipes.get(cakeLink.localId))
                assertEquals("Суп", soup.name)
                assertEquals("Сварите чечевицу.", soup.steps.single().text)
                val ingredient = soup.ingredients.single()
                assertEquals("Чечевица", ingredient.food?.name)
                assertEquals("г", ingredient.unit?.name)
                if (oldVersion >= 2) {
                    assertEquals("", ingredient.unit?.abbreviation)
                    assertEquals(true, ingredient.unit?.useFraction)
                    assertEquals(false, ingredient.unit?.useAbbreviation)
                }
                assertEquals(200.0, ingredient.quantity, 0.0)
                assertEquals(listOf(ingredient.id), soup.steps.single().ingredientIds)
                assertEquals("Пирог", cake.name)
                assertTrue(cake.ingredients.isEmpty())
                assertTrue(cake.steps.isEmpty())
                assertEquals("soup", soupLink.slug)
                assertEquals(ServerVersion, soupLink.serverVersion)
                assertTrue(soupLink.complete)
                assertEquals("cake", cakeLink.slug)
                assertNull(cakeLink.serverVersion)
                assertFalse(cakeLink.complete)
                if (oldVersion >= 2) {
                    assertEquals("local-soup", soupLink.localId)
                    assertEquals("local-cake", cakeLink.localId)
                    assertEquals(SoupJson, soupLink.base)
                    assertEquals(CakeJson, cakeLink.base)
                }
                assertEquals("Schema after opening version $oldVersion", 7, opened.version)

                val pass = MealieSyncPass(id = "pass", connectionId = "connection", full = true)
                if (oldVersion == 3) {
                    val resumed = checkNotNull(mealie.syncPass())
                    assertEquals("r-soup", resumed.position)
                    assertEquals(17, resumed.processed)
                    assertEquals(9, resumed.saved)
                    assertEquals(0, resumed.added + resumed.updated + resumed.unchanged)
                } else if (oldVersion == 5) {
                    val resumed = checkNotNull(mealie.syncPass())
                    assertEquals("Catalog", resumed.phase)
                    assertEquals("Forbidden", resumed.pause)
                    assertNull(resumed.position)
                    assertEquals(0, resumed.processed)
                    assertTrue(mealie.outgoingRecipesAfter(null, 10).isEmpty())
                } else {
                    assertNull(mealie.syncPass())
                }
                assertEquals(0, mealie.catalogCount(pass.id))
                mealie.saveSyncPass(pass)
                assertEquals(pass, mealie.observeSyncPass().first())
                val newCandidate = MissingCatalogLink(null, "r-new")
                mealie.upsertCatalog(
                    listOf(
                        MealieCatalogEntry(pass.id, "r-cake", CakeJson, missing = true),
                        MealieCatalogEntry(pass.id, "r-new", "{}", missing = true),
                        MealieCatalogEntry(pass.id, "r-other", "{}"),
                        MealieCatalogEntry("other-pass", "r-foreign", "{}", missing = true),
                    ),
                )
                assertEquals(
                    listOf(MissingCatalogLink(cakeLink.localId, "r-cake"), newCandidate),
                    mealie.missingCatalogLinks(pass.id, null, 2, true),
                )
                assertEquals(
                    listOf(newCandidate, MissingCatalogLink(soupLink.localId, "r-soup")),
                    mealie.missingCatalogLinks(pass.id, "r-cake", 2, true),
                )
                assertEquals(listOf(newCandidate), mealie.missingCatalogLinks(pass.id, "r-cake", 2, false))
                val soupEntry = MealieCatalogEntry(pass.id, "r-soup", SoupJson)
                mealie.upsertCatalog(listOf(soupEntry))
                assertEquals(listOf(soupEntry), mealie.catalogAfter(pass.id, "r-other", 1))
                assertTrue(mealie.missingCatalogLinks(pass.id, "r-new", 1, true).isEmpty())
                mealie.forgetAll()
                assertNull(mealie.syncPass())
                assertTrue(mealie.catalogEntries(pass.id).isEmpty())
            } finally {
                database.close()
            }
        }

    private fun createOldDatabase(context: Context) {
        val schema = File("schemas/app.aroma.data.local.AromaDatabase/$oldVersion.json").readText()
        val definition = Json.parseToJsonElement(schema).jsonObject.getValue("database").jsonObject
        val path = context.getDatabasePath(AromaDatabase.NAME)
        check(!path.exists()) { "Expected a fresh test directory: $path" }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            for (entry in definition.getValue("entities").jsonArray) {
                val entity = entry.jsonObject
                val table = entity.getValue("tableName").jsonPrimitive.content
                db.execSQL(entity.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                for (index in entity["indices"]?.jsonArray.orEmpty()) {
                    db.execSQL(index.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            definition.getValue("setupQueries").jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            if (oldVersion == 1) {
                db.execSQL(
                    "INSERT INTO recipe_detail (slug, id, json, cachedAt) VALUES ('soup', 'r-soup', ?, 0)",
                    arrayOf(SoupJson),
                )
                db.execSQL(
                    "INSERT INTO recipe_summary (id, slug, name, json, addedOn) VALUES ('r-cake', 'cake', 'Пирог', ?, '2026-01-02')",
                    arrayOf(CakeJson),
                )
            } else {
                db.execSQL(
                    "INSERT INTO recipe (id, name, description, servings, favorite, createdAt, updatedAt, userUpdatedAt) " +
                        "VALUES ('local-soup', 'Суп', '', 2, 0, 1, 2, 1), ('local-cake', 'Пирог', '', 0, 0, 1, 2, 1)",
                )
                db.execSQL(
                    "INSERT INTO ingredient (recipeId, position, id, quantity, note, unit_name, food_name) " +
                        "VALUES ('local-soup', 0, 'i1', 200, '', 'г', 'Чечевица')",
                )
                db.execSQL(
                    "INSERT INTO step (recipeId, position, id, text, ingredientIds) " +
                        "VALUES ('local-soup', 0, 's1', 'Сварите чечевицу.', 'i1')",
                )
                db.execSQL(
                    "INSERT INTO mealie_recipe (localId, mealieId, slug, serverVersion, localVersion, base, complete, favorite) " +
                        "VALUES ('local-soup', 'r-soup', 'soup', ?, 2, ?, 1, 0), ('local-cake', 'r-cake', 'cake', NULL, 2, ?, 0, 0)",
                    arrayOf(ServerVersion, SoupJson, CakeJson),
                )
            }
            if (oldVersion == 3) {
                db.execSQL(
                    "INSERT INTO mealie_sync_pass (slot, id, connectionId, full, localOnly, phase, portion, page, position, " +
                        "listed, processed, saved, pendingFull, pendingLocal, deferred) " +
                        "VALUES (0, 'pass', 'connection', 1, 0, 'Incoming', 1, 1, 'r-soup', 100, 17, 9, 0, 0, 0)",
                )
            }
            if (oldVersion == 5) {
                db.execSQL("UPDATE mealie_recipe SET localVersion = -1 WHERE localId = 'local-soup'")
                db.execSQL(
                    "INSERT INTO mealie_sync_pass (slot, id, connectionId, full, localOnly, phase, portion, page, position, " +
                        "listed, processed, saved, pendingFull, pendingLocal, deferred, pause) " +
                        "VALUES (0, 'pass', 'connection', 1, 0, 'Outgoing', 12, 4, 'local-cake', 100, 100, 9, 0, 0, 0, 'Forbidden')",
                )
            }
            db.version = oldVersion
        }
    }

    private companion object {
        const val ServerVersion = "2026-03-04T10:00:00"
        const val SoupJson =
            """{"id":"r-soup","slug":"soup","name":"Суп","updatedAt":"$ServerVersion",""" +
                """"recipeIngredient":[{"referenceId":"i1","quantity":200,"unit":{"name":"г"},"food":{"name":"Чечевица"}}],""" +
                """"recipeInstructions":[{"id":"s1","text":"Сварите чечевицу.","ingredientReferences":[{"referenceId":"i1"}]}]}"""
        const val CakeJson = """{"id":"r-cake","slug":"cake","name":"Пирог","dateAdded":"2026-01-02"}"""

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Room {0}")
        fun versions() = listOf(arrayOf(1), arrayOf(2), arrayOf(3), arrayOf(4), arrayOf(5), arrayOf(6))
    }
}
