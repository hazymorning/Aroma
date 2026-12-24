package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Bitmap
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.core.model.Step
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Interrupted runs, conflicts and reconnects lose and duplicate nothing, and idle runs write nothing. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealieSyncSafetyTest(private val version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mealie = FakeMealie(version)
    private lateinit var phone: SyncPhone

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        phone = SyncPhone("phone", folder.root, scope, SteppingClock())
        phone.signIn(mealie.url, mealie.email, mealie.password)
    }

    @After
    fun tearDown() {
        phone.close()
        mealie.close()
        scope.cancel()
        assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
    }

    private fun names(): List<String> =
        runBlocking {
            phone.data.recipes
                .read(RecipeQuery())
                .map { it.name }
                .sorted()
        }

    private fun mealieId(localId: String): String =
        runBlocking {
            phone.data.database
                .mealie()
                .recipeLink(localId)!!
                .mealieId
        }

    private fun mealieList(localId: String): String =
        runBlocking {
            phone.data.database
                .mealie()
                .link(MealieKind.List, localId)!!
                .mealieId
        }

    private fun items(list: String): List<String> =
        runBlocking {
            phone.data.shopping
                .list(list)
                .first()!!
                .items
                .map { it.note }
                .sorted()
        }

    private fun until(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MILLIS
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "Waited in vain" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(PHOTO_SIDE, PHOTO_SIDE, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    @Test
    fun `a successful HTTP response without a catalog does not remove recipes`() {
        mealie.addRecipe("Brot")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val before = runBlocking { phone.sync.status.first() }

        mealie.failWithEmptyObject("/api/recipes")
        phone.run()

        val after = runBlocking { phone.sync.status.first() }
        assertEquals(listOf("Brot"), names())
        assertEquals(before.lastSynced, after.lastSynced)
        assertTrue(after.failure != null)
    }

    @Test
    fun `a successful HTTP response without full recipe content preserves the linked card and progress`() = runBlocking {
        val id = mealie.addRecipe("Brot", id = "00000000-0000-4000-8000-000000000002")
        mealie.setPhoto(id, jpeg())
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val recipes = phone.data.recipes
        val links = phone.data.database.mealie()
        val before = recipes.get(recipes.read(RecipeQuery()).single().id)!!
        val link = links.recipeLink(before.id)!!
        val photo = phone.data.photos.load(before.photo!!, PhotoSize.Full)!!
        val bytes = photo.readBytes()
        val lastSynced = phone.sync.status.first().lastSynced

        val first = mealie.addRecipe("Suppe", id = "00000000-0000-4000-8000-000000000001")
        mealie.change(id, "description" to "Auf Mealie bearbeitet.")
        mealie.replyWithObject("/api/recipes/$id", JsonObject(mealie.recipe(id)!!.filterKeys { it == "id" || it == "slug" }))

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val status = phone.sync.status.first()
        assertEquals(SyncPause.InvalidResponse, status.progress?.pause)
        val progress = status.progress!!
        assertEquals(SyncPhase.Incoming, progress.phase)
        assertEquals(2, progress.listed)
        assertEquals(1, progress.processed)
        assertEquals(1, progress.saved)
        val pass = links.syncPass()!!
        assertEquals(first, pass.position)
        assertEquals(lastSynced, status.lastSynced)
        assertEquals(listOf("Brot", "Suppe"), names())
        assertEquals(before, recipes.get(before.id))
        assertEquals(link, links.recipeLink(before.id))
        assertArrayEquals(bytes, photo.readBytes())

        // Resume a checkpoint written by an older build with an empty ratings list.
        links.saveSyncPass(pass.copy(ratingsJson = "{}"))
        mealie.recover("/api/recipes/$id")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals("Auf Mealie bearbeitet.", recipes.get(before.id)?.description)
    }

    @Test
    fun `a successful HTTP response without ratings preserves the agreed rating and favorite`() = runBlocking {
        val id = mealie.addRecipe("Brot")
        mealie.rate(id, 4.0, favorite = true)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val recipes = phone.data.recipes
        val local = recipes.get(recipes.read(RecipeQuery()).single().id)!!
        val links = phone.data.database.mealie()
        val agreed = links.recipeLink(local.id)!!
        assertEquals(4.0, local.rating)
        assertTrue(local.isFavorite)
        assertEquals(4.0, agreed.rating)
        assertTrue(agreed.favorite)

        mealie.failWithEmptyObject("/api/users/self/ratings")
        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(SyncPause.InvalidResponse, phone.sync.status.first().progress?.pause)
        assertEquals(local, recipes.get(local.id))
        assertEquals(agreed, links.recipeLink(local.id))
    }

    @Test
    fun `recipe safety keeps a sent rating and favorite when saving the position fails`() = runBlocking {
        val id = mealie.addRecipe("Brot")
        mealie.rate(id, 2.0, favorite = false)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val database = phone.data.database
        val recipes = phone.data.recipes
        val localId = database.mealie().recipeLinkOf(id)!!.localId
        recipes.rate(localId, 5)
        recipes.setFavorite(localId, true)

        val sqlite = database.openHelper.writableDatabase
        sqlite.execSQL(
            """
            CREATE TRIGGER interrupt_rating BEFORE UPDATE ON mealie_sync_pass
            WHEN NEW.phase = 'Ratings' AND NEW.position IS NOT NULL
            BEGIN SELECT RAISE(ABORT, 'interrupted before saving position'); END
            """.trimIndent(),
        )
        try {
            assertEquals(MealieSync.Outcome.Done, phone.run(full = false))
            val pass = database.mealie().syncPass()!!
            assertEquals(SyncPhase.Ratings.name, pass.phase)
            assertNull(pass.position)
            assertEquals(RatingDto(id, 5.0, true), phone.api.ratings().ratings.single())
        } finally {
            sqlite.execSQL("DROP TRIGGER interrupt_rating")
        }

        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))
        assertNotNull(database.mealie().syncPass()!!.completedAt)
        assertEquals(5.0, recipes.get(localId)?.rating)
        assertEquals(true, recipes.get(localId)?.isFavorite)
    }

    @Test
    fun `recipe safety rejects an incomplete successful patch`() = invalidRecipeWrite("PATCH") { card ->
        JsonObject(card - "recipeIngredient" - "recipeInstructions")
    }

    @Test
    fun `recipe safety rejects a successful rename for another UUID`() = invalidRecipeWrite("PUT") { card ->
        JsonObject(card + ("id" to JsonPrimitive("00000000-0000-4000-8000-000000000003")))
    }

    private fun invalidRecipeWrite(method: String, response: (JsonObject) -> JsonObject) = runBlocking {
        val ingredients = JsonArray(listOf(JsonObject(mapOf("note" to JsonPrimitive("Mehl")))))
        val id = mealie.addRecipe("Brot", "recipeIngredient" to ingredients)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val recipes = phone.data.recipes
        val links = phone.data.database.mealie()
        val link = links.recipeLinkOf(id)!!
        val local = recipes.get(link.localId)!!
        if (method == "PUT") recipes.update(local.copy(name = "Roggenbrot"))
        else recipes.update(local.copy(description = "Auf dem Handy bearbeitet."))
        val edited = recipes.get(local.id)
        val path = "/api/recipes/$id"
        mealie.replyWithObject(path, response(mealie.recipe(id)!!), method)

        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(1, mealie.requests(method, path).size)
        val progress = phone.sync.status.first().progress
        assertEquals(SyncPause.InvalidResponse, progress?.pause)
        assertEquals(SyncPhase.Outgoing, progress?.phase)
        assertEquals(edited, recipes.get(local.id))
        assertEquals(link, links.recipeLink(local.id))
    }

    @Test
    fun `recipe safety keeps unsent user fields when full sync confirms deletion`() = runBlocking {
        val rated = mealie.addRecipe("Brot")
        val favorite = mealie.addRecipe("Suppe")
        val cooked = mealie.addRecipe("Kuchen")
        val unchanged = mealie.addRecipe("Salat")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val recipes = phone.data.recipes
        val links = phone.data.database.mealie()
        val ratedLocal = links.recipeLinkOf(rated)!!.localId
        val favoriteLocal = links.recipeLinkOf(favorite)!!.localId
        val cookedLocal = links.recipeLinkOf(cooked)!!.localId
        val unchangedLocal = links.recipeLinkOf(unchanged)!!.localId
        val cookedAt = Instant.parse("2025-01-02T12:00:00Z")
        recipes.rate(ratedLocal, 5)
        recipes.setFavorite(favoriteLocal, true)
        phone.data.database.recipes().cook(app.aroma.data.local.CookedEntity(java.util.UUID.randomUUID().toString(), cookedLocal, cookedAt.toEpochMilli()), cookedAt.toEpochMilli())
        for (id in listOf(rated, favorite, cooked, unchanged)) mealie.removeRecipe(id)

        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(5.0, recipes.get(ratedLocal)?.rating)
        assertEquals(true, recipes.get(favoriteLocal)?.isFavorite)
        assertEquals(cookedAt, recipes.get(cookedLocal)?.lastCooked)
        assertNull(recipes.get(unchangedLocal))
    }

    @Test
    fun `recipe safety keeps a listed linked card while direct reads return 404`() = runBlocking {
        val id = mealie.addRecipe("Brot")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val links = phone.data.database.mealie()
        val link = links.recipeLinkOf(id)!!
        val recipe = phone.data.recipes.get(link.localId)
        val path = "/api/recipes/$id"
        val reads = mealie.requests("GET", path).size
        mealie.change(id, "description" to "Auf Mealie bearbeitet.")
        mealie.fail(path, 404, method = "GET")

        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertEquals(reads + 2, mealie.requests("GET", path).size)
        assertEquals(link, links.recipeLinkOf(id))
        assertEquals(recipe, phone.data.recipes.get(link.localId))
    }

    @Test
    fun `403 keeps the checkpoint and waits for the user`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        mealie.addRecipe("Brot")
        mealie.fail("/api/recipes", 403)

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val progress = runBlocking { phone.sync.status.first() }.progress
        assertEquals(SyncPause.Forbidden, progress?.pause)
        assertEquals(0, progress?.listed)
    }

    @Test
    fun `a recipe push refused with 403 keeps the outgoing checkpoint and local edit`() = runBlocking {
        mealie.addRecipe("Brot")
        mealie.addRecipe("Suppe")
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val recipes = phone.data.recipes
        val links = phone.data.database.mealie()
        val (first, blocked) = recipes.read(RecipeQuery()).sortedBy { it.id }.map { recipes.get(it.id)!! }
        val link = links.recipeLink(blocked.id)!!
        for (recipe in listOf(first, blocked)) {
            recipes.update(recipe.copy(description = "Auf dem Handy bearbeitet."))
        }
        val edited = recipes.get(blocked.id)
        val path = "/api/recipes/${link.mealieId}"
        mealie.fail(path, 403, method = "PATCH")

        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(1, mealie.requests("PATCH", path).size)
        assertEquals(listOf("Brot", "Suppe"), names())
        assertEquals(edited, recipes.get(blocked.id))
        assertEquals(link, links.recipeLink(blocked.id))
        val pass = links.syncPass()!!
        assertEquals(SyncPhase.Outgoing.name, pass.phase)
        assertEquals(first.id, pass.position)
        assertEquals(null, pass.completedAt)
        assertEquals(SyncPause.Forbidden, phone.sync.status.first().progress?.pause)
    }

    @Test
    fun `a queued shopping update refused with 403 is sent after the ban is lifted`() = runBlocking {
        val list = mealie.addList("Wocheneinkauf", "Milch")
        val item = mealie.items(list).single().text("id")!!
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val before = phone.sync.status.first().lastSynced
        assertTrue(before != null)

        val links = phone.data.database.mealie()
        val payload = """{"note":"Hafermilch"}"""
        links.queue(listOf(MealieQueuedChange(listId = list, itemId = item, kind = "update", payload = payload, createdAt = 1L)))
        val queued = links.queued().single()
        val path = "$ITEMS/$item"
        mealie.fail(path, 403)

        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(listOf(payload), mealie.requests("PUT", path).map { it.body })
        assertEquals(listOf(queued), links.queued())
        val paused = phone.sync.status.first()
        assertEquals(before, paused.lastSynced)
        assertEquals(SyncPause.Forbidden, paused.progress?.pause)
        assertEquals("Milch", mealie.items(list).single().text("note"))

        mealie.recover(path)
        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(listOf(payload, payload), mealie.requests("PUT", path).map { it.body })
        assertTrue(links.queued().isEmpty())
        assertEquals("Hafermilch", mealie.items(list).single().text("note"))
        assertTrue(phone.sync.status.first().lastSynced!! > before!!)
    }

    @Test
    fun `429 with Retry-After keeps the checkpoint and delays a new portion`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        mealie.addRecipe("Brot")
        mealie.fail("/api/recipes", 429, retryAfter = "120")

        assertEquals(MealieSync.Outcome.TryAgain, phone.run())

        val pass = runBlocking { phone.data.database.mealie().syncPass() }
        val progress = runBlocking { phone.sync.status.first() }.progress
        assertEquals(SyncPause.Retry, progress?.pause)
        assertTrue(pass?.retryAt != null)
        assertTrue((pass?.portion ?: 0) > 0)
    }

    @Test
    fun `a full Mealie 3 33 catalog advances by UUID until an empty page`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        for (number in 101 downTo 1) {
            val id = "00000000-0000-4000-8000-${number.toString().padStart(12, '0')}"
            mealie.addRecipe("Test recipe $number", id = id)
        }

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val pages = mealie.requests("GET", "/api/recipes")
        assertEquals(
            listOf(null, "id > \"00000000-0000-4000-8000-000000000100\"", "id > \"00000000-0000-4000-8000-000000000101\""),
            pages.map { it.url.queryParameter("queryFilter") },
        )
        assertTrue(pages.all { it.url.queryParameter("page") == "1" && it.url.queryParameter("orderBy") == "id" })
        assertEquals(101, names().size)
    }

    @Test
    fun `a stable large catalog keeps one local link per UUID and does not reread confirmed cards`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        val server = mealie.addRecipes(LARGE_LIBRARY_SIZE)
        runBlocking {
            val database = phone.data.database
            database.withTransaction {
                server.forEachIndexed { index, (id, updatedAt) ->
                    val time = Instant.ofEpochMilli(index.toLong())
                    phone.data.recipes.write(
                        app.aroma.core.model.Recipe(id = id, name = "Recipe ${index + 1}", createdAt = time, updatedAt = time),
                        index.toLong(),
                    )
                }
                database.mealie().upsertRecipeLinks(
                    server.mapIndexed { index, (id, updatedAt) ->
                        MealieRecipeLink(
                            localId = id,
                            mealieId = id,
                            slug = "recipe-${index + 1}",
                            serverVersion = updatedAt,
                            localVersion = index.toLong(),
                            base = "{}",
                            complete = true,
                            photoVersion = null,
                            photoId = null,
                            rating = null,
                            favorite = false,
                        )
                    },
                )
            }
        }

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val links = runBlocking { phone.data.database.mealie().recipeLinks() }
        assertEquals(LARGE_LIBRARY_SIZE, links.size)
        assertEquals(LARGE_LIBRARY_SIZE, links.map { it.mealieId }.toSet().size)
        assertEquals(LARGE_CATALOG_PAGES + 1, mealie.requests("GET", "/api/recipes").size)
        assertTrue(mealie.requests.none { it.method == "GET" && Regex("""/api/recipes/[^/]+""").matches(it.path) })
    }

    @Test
    fun `a catalog interrupted after one page resumes from the confirmed UUID`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        val boundary = "00000000-0000-4000-8000-000000000100"
        for (number in 101 downTo 1) {
            val id = "00000000-0000-4000-8000-${number.toString().padStart(12, '0')}"
            mealie.addRecipe("Test recipe $number", id = id)
        }

        mealie.unavailableCatalogAfter = boundary
        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val before = mealie.requests("GET", "/api/recipes").size
        mealie.unavailableCatalogAfter = null
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val resumed = mealie.requests("GET", "/api/recipes").drop(before)
        assertEquals("id > \"$boundary\"", resumed.first().url.queryParameter("queryFilter"))
        assertEquals(2, resumed.size)
        assertEquals(101, names().size)
    }

    @Test
    fun `an older server resumes after verifying the last numbered page`() {
        assumeTrue(version == FakeMealie.Version.V2)
        for (number in 201 downTo 1) {
            mealie.addRecipe("Test recipe $number")
        }

        mealie.unavailableCatalogPage = 3
        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val before = mealie.requests("GET", "/api/recipes").size
        mealie.unavailableCatalogPage = null
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val resumed = mealie.requests("GET", "/api/recipes").drop(before)
        assertEquals(listOf("2", "3"), resumed.map { it.url.queryParameter("page") })
        assertEquals(201, names().size)
    }

    @Test
    fun `an older server resumes at page two when page one is unchanged`() = runBlocking {
        assumeTrue(version == FakeMealie.Version.V2)
        val server = mealie.addRecipes(101)
        val links = phone.data.database.mealie()

        mealie.unavailableCatalogPage = 2
        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Catalog.name, checkpoint.phase)
        assertEquals(2, checkpoint.page)
        assertEquals(100, links.catalogCount(checkpoint.id))
        val before = mealie.requests("GET", "/api/recipes").size
        mealie.unavailableCatalogPage = null
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val resumed = mealie.requests("GET", "/api/recipes").drop(before)
        assertEquals(listOf("1", "2"), resumed.map { it.url.queryParameter("page") })
        assertEquals(server.map { it.first }.sorted(), links.recipeLinks().map { it.mealieId }.sorted())
        assertEquals(mealie.recipeNames.sorted(), names())
    }

    @Test
    fun `an older server restarts when an early numbered row changes with the same tail`() = runBlocking {
        assumeTrue(version == FakeMealie.Version.V2)
        val links = phone.data.database.mealie()
        val kept = mealie.addRecipe("Already linked")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val keptLink = links.recipeLinkOf(kept)!!

        val server = mealie.addRecipes(100)
        val previousTail = phone.api.recipes(1, 100, orderBy = "updated_at", orderDirection = "desc").items.last()
        val sync: ServerSync = phone.sync
        mealie.unavailableCatalogPage = 2
        sync.syncNow()
        withTimeout(WAIT_MILLIS) { sync.status.first { it.progress?.phase == SyncPhase.Organizers } }
        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Catalog.name, checkpoint.phase)
        assertEquals(2, checkpoint.page)
        assertEquals(server.map { it.first }.sorted(), links.catalogEntries(checkpoint.id).map { it.id })

        val removed = server[98].first
        mealie.removeRecipe(removed)
        val replacement = mealie.addRecipe("Replacement")
        val first = phone.api.recipes(1, 100, orderBy = "updated_at", orderDirection = "desc")
        assertEquals(101, first.total)
        assertEquals(previousTail, first.items.last())
        val before = mealie.requests("GET", "/api/recipes").size

        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val resumed = mealie.requests("GET", "/api/recipes").drop(before)
        assertEquals(listOf("1", "1", "2"), resumed.map { it.url.queryParameter("page") })
        assertEquals(checkpoint.id, links.syncPass()!!.id)
        val currentIds = first.items.map { it.id }.sorted()
        assertEquals(currentIds, links.catalogEntries(checkpoint.id).map { it.id })
        assertEquals(keptLink, links.recipeLinkOf(kept))
        assertEquals(listOf("Already linked"), names())

        mealie.unavailableCatalogPage = null
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals((currentIds + kept).sorted(), links.recipeLinks().map { it.mealieId }.sorted())
        assertNotNull(links.recipeLinkOf(replacement))
        assertNull(links.recipeLinkOf(removed))
        assertEquals(keptLink.localId, links.recipeLinkOf(kept)!!.localId)
        assertEquals(mealie.recipeNames.sorted(), names())
    }

    @Test
    fun `a failed full card request preserves the confirmed incoming progress`() {
        assumeTrue(version == FakeMealie.Version.Latest)
        val first = mealie.addRecipe("First", id = "00000000-0000-4000-8000-000000000001")
        val second = mealie.addRecipe("Second", id = "00000000-0000-4000-8000-000000000002")
        mealie.fail("/api/recipes/$second", 503)

        assertEquals(MealieSync.Outcome.TryAgain, phone.run())
        val progress = runBlocking { phone.sync.status.first() }.progress
        assertEquals(SyncPause.Retry, progress?.pause)
        assertEquals(2, progress?.listed)
        assertEquals(1, progress?.processed)
        assertEquals(1, progress?.saved)
        assertEquals(listOf("First"), names())

        val reads = mealie.requests("GET", "/api/recipes/$first").size
        mealie.recover("/api/recipes/$second")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertEquals(reads, mealie.requests("GET", "/api/recipes/$first").size)
        assertEquals(listOf("First", "Second"), names())
    }

    @Test
    fun `a new catalog recipe is saved after one missing card response`() = runBlocking {
        val id = mealie.addRecipe("Suppe")
        val path = "/api/recipes/$id"
        mealie.fail(path, 404, method = "GET", once = true)

        assertEquals(MealieSync.Outcome.Done, phone.run())

        val links = phone.data.database.mealie()
        val pass = links.syncPass()!!
        assertTrue(pass.full)
        assertNotNull(pass.completedAt)
        assertEquals(1, pass.listed)
        assertEquals(2, mealie.requests("GET", path).size)
        assertEquals(1, pass.processed)
        assertEquals(1, pass.saved)
        val recipe = phone.data.recipes.read(RecipeQuery()).single()
        assertEquals("Suppe", recipe.name)
        val link = links.recipeLinks().single()
        assertEquals(recipe.id, link.localId)
        assertEquals(id, link.mealieId)
        assertEquals(listOf("Suppe"), mealie.recipeNames)
    }

    @Test
    fun `a second missing card response without a link confirms the position`() = runBlocking {
        val kept = mealie.addRecipe("Brot", id = "00000000-0000-4000-8000-000000000002")
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val keptCard = mealie.recipe(kept)!!
        val links = phone.data.database.mealie()
        val localId = links.recipeLinkOf(kept)!!.localId
        val id = mealie.addRecipe("Suppe", id = "00000000-0000-4000-8000-000000000001")
        val path = "/api/recipes/$id"
        mealie.fail(path, 404, method = "GET")

        // Pause on the next Missing candidate to read the confirmed position from Room.
        mealie.removeRecipe(kept)
        val next = "/api/recipes/$kept"
        mealie.fail(next, 503, method = "GET")
        assertEquals(MealieSync.Outcome.TryAgain, phone.run())

        val pass = links.syncPass()!!
        assertEquals(SyncPhase.Missing.name, pass.phase)
        assertEquals(id, pass.position)
        assertEquals(1, pass.listed)
        assertEquals(1, pass.processed)
        assertEquals(0, pass.saved)
        assertEquals(2, mealie.requests("GET", path).size)
        assertNull(links.recipeLinkOf(id))
        assertEquals(localId, phone.data.recipes.read(RecipeQuery()).single().id)

        mealie.replyWithObject(next, keptCard)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        assertNotNull(links.syncPass()!!.completedAt)
        assertEquals(2, mealie.requests("GET", path).size)
        assertEquals(localId, links.recipeLinks().single().localId)
        assertEquals(localId, phone.data.recipes.read(RecipeQuery()).single().id)
    }

    @Test
    fun `a held recipe read keeps rating favorite and cooking changes`() = heldRecipeRead(conflict = false)

    @Test
    fun `a held recipe read keeps cleared rating and favorite during a conflict`() = heldRecipeRead(conflict = true)

    private fun heldRecipeRead(conflict: Boolean) = runBlocking {
        val id = mealie.addRecipe("Brot", id = "00000000-0000-4000-8000-000000000001")
        val nextId = mealie.addRecipe("Suppe", id = "00000000-0000-4000-8000-000000000002")
        if (conflict) {
            mealie.setPhoto(id, jpeg())
            mealie.rate(id, 4.0, favorite = true)
        }
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val recipes = phone.data.recipes
        val rows = phone.data.database.recipes()
        val links = phone.data.database.mealie()
        val before = links.recipeLinkOf(id)!!
        val localId = before.localId
        mealie.change(id, "description" to "Auf Mealie bearbeitet.")
        if (conflict) {
            mealie.change(
                id,
                "recipeInstructions" to
                    MealieJson.parseToJsonElement("""[{"title": "", "text": "In Mealie gebacken.", "ingredientReferences": []}]"""),
            )
        }
        mealie.change(nextId, "description" to "Auch bearbeitet.")
        val card = mealie.hold("/api/recipes/$id", method = "GET")
        val photoPath = "/api/media/recipes/$id/images/original.webp"
        var photo = if (conflict) mealie.hold(photoPath, method = "GET") else null
        val next = mealie.hold("/api/recipes/$nextId", method = "GET")
        val sync: ServerSync = phone.sync
        val cooked = Instant.parse("2026-11-23T18:45:00Z")
        val stars = if (conflict) 0 else 5
        val expectedRating = stars.takeIf { it > 0 }?.toDouble()
        val favorite = !conflict
        sync.syncNow()
        withTimeout(WAIT_MILLIS) { sync.status.first { it.progress?.phase == SyncPhase.Organizers } }
        val running = async(Dispatchers.IO) { phone.sync.run(full = true) }
        val userUpdatedAt = try {
            until { card.waiting > 0 }
            assertNull(links.syncPass()!!.position)
            assertEquals(before, links.recipeLink(localId))
            photo?.let { firstPhoto ->
                recipes.update(recipes.get(localId)!!.copy(steps = listOf(Step("local", text = "Auf dem Handy gebacken."))))
                card.release()
                // The conflict copy loads its Mealie photo after the local merge snapshot.
                until { firstPhoto.waiting > 0 }
                recipes.update(recipes.get(localId)!!.copy(steps = listOf(Step("local", text = "Nochmals bearbeitet."))))
                val retryPhoto = mealie.hold(photoPath, method = "GET")
                photo = retryPhoto
                firstPhoto.release()
                until { retryPhoto.waiting > 0 }
                assertNull(links.syncPass()!!.position)
            }
            val contentVersion = rows.recipe(localId)!!.updatedAt
            recipes.rate(localId, stars)
            recipes.setFavorite(localId, favorite)
            phone.data.database.recipes().cook(app.aroma.data.local.CookedEntity(java.util.UUID.randomUUID().toString(), localId, cooked.toEpochMilli()), cooked.toEpochMilli())
            val edited = rows.recipe(localId)!!
            assertEquals(contentVersion, edited.updatedAt)
            card.release()
            photo?.release()

            until { next.waiting > 0 }
            val checkpoint = withTimeout(WAIT_MILLIS) {
                links.observeSyncPass().first { it?.position == id }!!
            }
            assertEquals(SyncPhase.Incoming.name, checkpoint.phase)
            assertEquals(id, checkpoint.position)
            assertEquals(1, checkpoint.processed)
            val merged = recipes.get(localId)!!
            assertEquals("Auf Mealie bearbeitet.", merged.description)
            assertEquals(Triple(expectedRating, favorite, cooked), Triple(merged.rating, merged.isFavorite, merged.lastCooked))
            assertEquals(edited.userUpdatedAt, rows.recipe(localId)!!.userUpdatedAt)
            val agreed = links.recipeLink(localId)!!
            assertEquals(before.rating, agreed.rating)
            assertEquals(before.favorite, agreed.favorite)
            if (conflict) assertEquals(listOf("Nochmals bearbeitet."), merged.steps.map { it.text })
            edited.userUpdatedAt
        } finally {
            card.release()
            photo?.release()
            next.release()
        }
        assertEquals(MealieSync.Outcome.Done, running.await())
        assertNotNull(links.syncPass()!!.completedAt)
        val merged = recipes.get(localId)!!
        assertEquals(Triple(expectedRating, favorite, cooked), Triple(merged.rating, merged.isFavorite, merged.lastCooked))
        assertEquals(userUpdatedAt, rows.recipe(localId)!!.userUpdatedAt)
        val sent = mealie.requests("POST", "/api/users/${mealie.userId}/ratings/$id").single()
        assertEquals(RatingUpdateDto(stars.toDouble(), favorite), MealieJson.decodeFromString(RatingUpdateDto.serializer(), sent.body))
        assertEquals(1, names().count { it == "Brot" })
        assertEquals(if (conflict) 1 else 0, names().count { it.startsWith("Brot (other version") })
        assertEquals(if (conflict) 3 else 2, names().size)
        assertEquals(1, mealie.recipeNames.count { it == "Brot" })
    }

    @Test
    fun `a new item a run could not send is made by the next one, not lost`() {
        val list = runBlocking { phone.data.shopping.createList("Wocheneinkauf") }
        phone.run()
        runBlocking { phone.data.shopping.add(list, listOf("Eier")) }
        mealie.fail(ITEMS, SERVICE_UNAVAILABLE)

        assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
        mealie.recover(ITEMS)
        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        assertEquals(listOf("Eier"), items(list))
        assertEquals(listOf("Eier"), mealie.items(mealieList(list)).map { it.text("note") })
    }

    @Test
    fun `the version that loses a conflict is kept, also where the run is cut short on the way`() {
        val id = runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Brot", steps = listOf(Step("a", text = "Kneten.")))) }
        phone.run()
        val mealieId = mealieId(id)
        mealie.setPhoto(mealieId, jpeg())
        phone.run()
        mealie.change(
            mealieId,
            "recipeInstructions" to
                MealieJson.parseToJsonElement("""[{"title": "", "text": "In Mealie gebacken.", "ingredientReferences": []}]"""),
        )
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(id)!!
                    .copy(steps = listOf(Step("b", text = "Auf dem Handy gebacken."))),
            )
        }
        val photo = "/api/media/recipes/$mealieId/images/original.webp"
        mealie.fail(photo, SERVICE_UNAVAILABLE)

        assertEquals(MealieSync.Outcome.TryAgain, phone.run(full = false))
        mealie.recover(photo)
        assertEquals(MealieSync.Outcome.Done, phone.run(full = false))

        val beside = names().single { it.startsWith("Brot (other version") }
        val kept =
            runBlocking {
                phone.data.recipes.get(
                    phone.data.recipes
                        .read(RecipeQuery())
                        .single { it.name == beside }
                        .id,
                )!!
            }
        assertEquals(listOf("In Mealie gebacken."), kept.steps.map { it.text })
        assertEquals(listOf("Auf dem Handy gebacken."), mealie.recipe(mealieId)!!["recipeInstructions"].objects().map { it.text("text") })
    }

    @Test
    fun `a photo opened during an offline download is downloaded only once`() = runBlocking {
        val id = mealie.addRecipe("Brot")
        mealie.setPhoto(id, jpeg())
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val photo = Photo(checkNotNull(phone.data.database.mealie().recipeLinkOf(id)?.photoId))
        val photos = phone.data.photos
        val path = "/api/media/recipes/$id/images/$ORIGINAL_PHOTO"
        val held = mealie.hold(path, "GET")

        phone.sync.setPhotosOffline(true)
        val syncing = async { phone.sync.run(full = true) }
        try {
            withTimeout(WAIT_MILLIS) { while (held.waiting == 0) delay(POLL_MILLIS) }
            val card = async(start = CoroutineStart.UNDISPATCHED) { photos.load(photo, PhotoSize.Full) }
            withTimeoutOrNull(1_000) { while (held.waiting < 2) delay(POLL_MILLIS) }
            held.release()
            assertEquals(photos.file(photo, PhotoSize.Full), card.await())
        } finally {
            held.release()
        }

        assertEquals(MealieSync.Outcome.Done, syncing.await())
        assertEquals(1, mealie.requests("GET", path).size)
        assertTrue(PhotoSize.entries.all { photos.has(photo, it) })
    }

    @Test
    fun `a photo write failure pauses at the last saved UUID and resumes the same download`() = runBlocking {
        val first = mealie.addRecipe("Brot", id = "00000000-0000-4000-8000-000000000001")
        val second = mealie.addRecipe("Suppe", id = "00000000-0000-4000-8000-000000000002")
        val bytes = jpeg()
        mealie.setPhoto(first, bytes)
        mealie.setPhoto(second, bytes)
        assertEquals(MealieSync.Outcome.Done, phone.run())
        val sync: ServerSync = phone.sync
        val links = phone.data.database.mealie()
        val photos = phone.data.photos
        val firstPhoto = Photo(checkNotNull(links.recipeLinkOf(first)?.photoId))
        val secondPhoto = Photo(checkNotNull(links.recipeLinkOf(second)?.photoId))
        val photoFolder = phone.data.photoFolder
        assertTrue(photoFolder.mkdirs() || photoFolder.isDirectory)
        val blocked = photoFolder.resolve(secondPhoto.id)
        assertTrue(blocked.createNewFile())

        sync.setPhotosOffline(true)
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val paused = sync.status.first()
        assertEquals(SyncPhase.Photos, paused.progress?.phase)
        assertEquals(SyncPause.Storage, paused.progress?.pause)
        assertNull(paused.failure)
        assertEquals(first, links.syncPass()?.position)
        assertTrue(PhotoSize.entries.all { photos.has(firstPhoto, it) })
        assertTrue(PhotoSize.entries.none { photos.has(secondPhoto, it) })
        val firstPath = "/api/media/recipes/$first/images/$ORIGINAL_PHOTO"
        val secondPath = "/api/media/recipes/$second/images/$ORIGINAL_PHOTO"
        assertEquals(1, mealie.requests("GET", firstPath).size)
        assertEquals(1, mealie.requests("GET", secondPath).size)

        assertTrue(blocked.renameTo(blocked.resolveSibling("${blocked.name}.blocked")))
        sync.syncNow()
        withTimeout(WAIT_MILLIS) { sync.status.first { it.progress?.phase == SyncPhase.Photos && it.progress.pause == null } }
        assertEquals(first, links.syncPass()?.position)
        assertEquals(MealieSync.Outcome.Done, phone.run())

        assertNull(sync.status.first().progress)
        assertEquals(second, links.syncPass()?.position)
        assertTrue(PhotoSize.entries.all { photos.has(secondPhoto, it) })
        assertEquals(1, mealie.requests("GET", firstPath).size)
        assertEquals(2, mealie.requests("GET", secondPath).size)
    }

    @Test
    fun `unreadable bytes in a successful photo response pause as an invalid response`() = runBlocking {
        val id = mealie.addRecipe("Brot")
        mealie.setPhoto(id, byteArrayOf(1, 2, 3))
        val sync: ServerSync = phone.sync

        sync.setPhotosOffline(true)
        assertEquals(MealieSync.Outcome.Done, phone.run())

        val paused = sync.status.first().progress
        assertEquals(SyncPhase.Photos, paused?.phase)
        assertEquals(SyncPause.InvalidResponse, paused?.pause)
        assertNull(phone.data.database.mealie().syncPass()?.position)
        assertEquals(1, mealie.requests("GET", "/api/media/recipes/$id/images/$ORIGINAL_PHOTO").size)
    }

    @Test
    fun `a full catalog repairs unconfirmed swapped links without writing to Mealie`() = runBlocking {
        val page = "https://example.org/book"
        val soup = mealie.addRecipe("Soup", "orgURL" to page)
        val cake = mealie.addRecipe("Cake", "orgURL" to page)
        phone.run()
        val links = phone.data.database.mealie()
        val first = checkNotNull(links.recipeLinkOf(soup))
        val second = checkNotNull(links.recipeLinkOf(cake))
        links.deleteRecipeLink(first.localId)
        links.deleteRecipeLink(second.localId)
        links.upsertRecipeLinks(
            listOf(
                first.copy(localId = second.localId, localVersion = NOT_AGREED),
                second.copy(localId = first.localId, localVersion = NOT_AGREED),
            ),
        )
        links.protectRestored(first.localId)
        links.protectRestored(second.localId)
        val before = mealie.requests.size
        phone.run()
        assertEquals(first.localId, links.recipeLinkOf(soup)!!.localId)
        assertEquals(second.localId, links.recipeLinkOf(cake)!!.localId)
        assertEquals(2, phone.data.database.recipes().count())
        assertTrue(mealie.requests.drop(before).none { it.method != "GET" && it.path.startsWith("/api/recipes") })
    }

    @Test
    fun `shared sources and distinct video queries never cross link cards`() = runBlocking {
        val page = "https://example.org/book"
        val soup = mealie.addRecipe("Soup", "orgURL" to page)
        val cake = mealie.addRecipe("Cake", "orgURL" to page)
        val video = mealie.addRecipe("Bread", "orgURL" to "https://example.org/watch?v=A")
        phone.data.recipes.add(Recipe(id = "", name = "Cake", sourceUrl = page))
        phone.data.recipes.add(Recipe(id = "", name = "Bread", sourceUrl = "https://example.org/watch?v=B"))
        phone.run()
        val links = phone.data.database.mealie()
        assertEquals("Soup", phone.data.recipes.get(links.recipeLinkOf(soup)!!.localId)!!.name)
        assertEquals("Cake", phone.data.recipes.get(links.recipeLinkOf(cake)!!.localId)!!.name)
        assertEquals("https://example.org/watch?v=A", phone.data.recipes.get(links.recipeLinkOf(video)!!.localId)!!.sourceUrl)
        assertEquals(4, links.recipeLinks().size)
    }

    @Test
    fun `recipes of one name from different sources stay two at the first connection`() {
        mealie.addRecipe("Pizza", "orgURL" to "https://example.com/pizza")
        runBlocking { phone.data.recipes.add(Recipe(id = "", name = "Pizza", sourceUrl = "https://example.org/pizza")) }

        phone.run()

        assertEquals(listOf("Pizza", "Pizza (1)"), names())
        assertEquals(2, mealie.recipeNames.size)
    }

    @Test
    fun `removing Mealie's data from the phone keeps what the phone changed and did not send`() {
        mealie.addRecipe("Brot")
        mealie.addRecipe("Kuchen")
        phone.run()
        val cake =
            runBlocking {
                phone.data.recipes
                    .read(RecipeQuery())
                    .single { it.name == "Kuchen" }
                    .id
            }
        runBlocking {
            phone.data.recipes.update(
                phone.data.recipes
                    .get(cake)!!
                    .copy(description = "Noch nicht in Mealie"),
            )
        }

        runBlocking { phone.sync.disconnect(AfterDisconnect.RemoveData) }

        assertEquals(listOf("Kuchen"), names())
    }

    @Test
    fun `a token Mealie could not take back at disconnect is taken back when the app starts again`() {
        val token =
            phone.connection.session.value!!
                .token
        val api = MealieClientFactory("Aroma-Test") { null }.create(MealieConnection.baseUrl(mealie.url))
        mealie.refusing = true
        runBlocking { phone.sync.disconnect(AfterDisconnect.KeepData) }
        mealie.refusing = false
        assertTrue(runCatching { runBlocking { api.currentUser("Bearer $token") } }.isSuccess)

        phone.sync.start()

        until { runCatching { runBlocking { api.currentUser("Bearer $token") } }.isFailure }
    }

    private companion object {
        const val ITEMS = "/api/households/shopping/items"
        const val LARGE_LIBRARY_SIZE = 20_807
        const val LARGE_CATALOG_PAGES = 209
        const val SERVICE_UNAVAILABLE = 503
        const val PHOTO_SIDE = 32
        const val QUALITY = 90
        const val WAIT_MILLIS = 20_000L
        const val POLL_MILLIS = 50L

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
