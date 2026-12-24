package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class MealiePortionTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `twenty new cards can download together but only the confirmed prefix advances`() = withPhone { phone, mealie ->
        val links = phone.data.database.mealie()
        val pass = MealieSyncPass(
            id = "parallel",
            connectionId = phone.connection.session.value!!.let { it.connectionId ?: it.catalogConnectionId },
            full = true,
            phase = SyncPhase.Incoming.name,
            ratingsJson = "{}",
        )
        val ids = (1..21).map(::orderedId)
        links.saveSyncPass(pass)
        links.upsertCatalog(ids.map { id ->
            mealie.addRecipe(id, id = id)
            MealieCatalogEntry(pass.id, id, MealieJson.encodeToString(RecipeSummaryDto(id = id, slug = id)))
        })
        val holds = ids.take(20).map { mealie.hold("$RECIPES/$it") }
        val work = async { phone.portion(pass) }
        try {
            withTimeout(5_000) { while (holds.any { it.waiting == 0 }) delay(10) }
            assertTrue(mealie.requests("GET", "$RECIPES/${ids.last()}").isEmpty())
            holds.drop(1).forEach { it.release() }
            assertNull(links.syncPass()!!.position)
            assertTrue(links.recipeLinks().isEmpty())
        } finally {
            holds.forEach { it.release() }
            work.join()
        }
        assertEquals(MealieSync.Outcome.Done, work.await())
        assertEquals(ids, links.recipeLinks().map { it.mealieId }.sorted())
        assertEquals(ids.size, links.syncPass()!!.processed)
        assertEquals(ids.size, links.syncPass()!!.added)
    }

    @Test
    fun `new cards commit only the prefix before a failed download`() = withPhone { phone, mealie ->
        val links = phone.data.database.mealie()
        val pass = MealieSyncPass(
            id = "prefix",
            connectionId = phone.connection.session.value!!.let { it.connectionId ?: it.catalogConnectionId },
            full = true,
            phase = SyncPhase.Incoming.name,
            ratingsJson = "{}",
        )
        links.saveSyncPass(pass)
        val ids = (1..20).map(::orderedId)
        links.upsertCatalog(ids.map { id ->
            mealie.addRecipe(id, id = id)
            MealieCatalogEntry(pass.id, id, MealieJson.encodeToString(RecipeSummaryDto(id = id, slug = id)))
        })
        mealie.fail("$RECIPES/${ids[16]}", 403, method = "GET", once = true)
        phone.portion(pass)
        assertEquals(ids.take(16), links.recipeLinks().map { it.mealieId }.sorted())
        assertEquals(ids[15], links.syncPass()!!.position)
        assertEquals(16, links.syncPass()!!.added)
    }

    @Test
    fun `a large ratings response stays out of the checkpoint`() = withPhone { phone, mealie ->
        repeat(24000) { mealie.rate(orderedId(it), 4.0, true) }
        val id = mealie.addRecipe("Soup")
        mealie.rate(id, 5.0, false)
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        assertNull(links.syncPass()!!.ratingsJson)
        assertEquals(5.0, phone.data.recipes.get(links.recipeLinkOf(id)!!.localId)!!.rating)
    }

    @Test
    fun `the next pass distinguishes existing edited and new recipes`() = withPhone { phone, mealie ->
        val edited = mealie.addRecipe("Soup")
        mealie.addRecipe("Toast")
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        mealie.change(edited, "description" to "New description")
        mealie.addRecipe("Cake")
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val pass = phone.data.database.mealie().syncPass()!!
        assertEquals(3, pass.processed)
        assertEquals(1, pass.added)
        assertEquals(1, pass.updated)
        assertEquals(1, pass.unchanged)
    }

    @Test
    fun portionLogRecordsMalformedJson() = assertPortionLog(
        MockResponse.Builder().addHeader("X-Test-Marker", SECRET).body("{\"$SECRET\":").build(),
        "stage=decode http=200",
    )

    @Test
    fun portionLogRecordsInvalidJsonShape() = assertPortionLog(
        MockResponse.Builder().body("[\"$SECRET\"]").build(),
        "stage=decode http=200",
        path = RECIPES,
    )

    @Test
    fun portionLogRecordsInterruptedBody() = assertPortionLog(
        MockResponse.Builder().body(SECRET).setHeader("Content-Length", 1024)
            .onResponseEnd(SocketEffect.CloseSocket()).build(),
        "stage=transfer http=200",
    )

    @Test
    fun portionLogKeepsNonSuccessCodeWhenBodyIsInterrupted() = assertPortionLog(
        MockResponse.Builder().code(503).body(SECRET).setHeader("Content-Length", 1024)
            .onResponseEnd(SocketEffect.CloseSocket()).build(),
        "stage=transfer http=503",
    )

    @Test
    fun portionLogRecordsMissingHeaders() = assertPortionLog(
        MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build(),
        "stage=request http=null",
    )

    private fun assertPortionLog(response: MockResponse, diagnostic: String, path: String = USER) = withPhone { phone, mealie ->
        val pass = MealieSyncPass(
            id = "diagnostics",
            connectionId = phone.connection.session.value!!.let { it.connectionId ?: it.catalogConnectionId },
            full = true,
            localOnly = false,
            phase = SyncPhase.Catalog.name,
        )
        phone.data.database.mealie().saveSyncPass(pass)
        mealie.reply(path, response)
        phone.portion(pass)

        val entry = ShadowLog.getLogsForTag("AromaMealieSync").single { "pass=${pass.id} " in it.msg }
        assertTrue(entry.msg, diagnostic in entry.msg)
        assertTrue(entry.msg, SECRET !in entry.msg)
        assertTrue(entry.msg, mealie.url !in entry.msg && phone.connection.session.value!!.token !in entry.msg)
        assertNull(entry.throwable)
    }

    @Test
    fun `incoming counts scope verification and stops before the 100th known card`() = withPhone { phone, mealie ->
        val links = phone.data.database.mealie()
        val session = phone.connection.session.value!!
        val pass =
            MealieSyncPass(
                id = "known-cards",
                connectionId = session.connectionId ?: session.catalogConnectionId,
                full = false,
                phase = SyncPhase.Incoming.name,
                ratingsJson = "{}",
            )
        val ids = (1..101).map(::orderedId)
        links.saveSyncPass(pass)
        seedKnownCards(phone, pass, ids)
        val sql = phone.data.database.openHelper.writableDatabase
        sql.execSQL("CREATE TABLE checkpoints (position TEXT)")
        sql.execSQL(
            "CREATE TRIGGER record_progress AFTER UPDATE ON mealie_sync_pass WHEN NEW.processed > OLD.processed " +
                "BEGIN INSERT INTO checkpoints VALUES (NEW.position); END",
        )
        val before = mealie.requests.size

        assertEquals(MealieSync.Outcome.Done, phone.portion(pass))

        val checkpoint = links.syncPass()!!
        assertEquals(99, checkpoint.processed)
        assertEquals(99, checkpoint.unchanged)
        assertEquals(SyncPhase.Incoming.name, checkpoint.phase)
        assertEquals(ids[98], checkpoint.position)
        sql.query("SELECT position FROM checkpoints").use { assertEquals(1, it.count) }
        assertEquals(pass.portion + 1, checkpoint.portion)
        assertEquals(listOf(USER), mealie.requests.drop(before).map { it.path })
        assertEquals(MealieSync.Outcome.Done, phone.portion(checkpoint))
        assertEquals(101, links.syncPass()!!.processed)
        assertEquals(listOf(USER, USER), mealie.requests.drop(before).map { it.path })
    }

    @Test
    fun `organizers continue in the next portion without losing or repeating entries`() = withPhone { phone, mealie ->
        val links = phone.data.database.mealie()
        val session = phone.connection.session.value!!
        val pass = MealieSyncPass(id = "organizer-budget", connectionId = session.connectionId ?: session.catalogConnectionId, full = true)
        val kinds = mapOf(MealieKind.Category to "categories", MealieKind.Tag to "tags", MealieKind.Tool to "tools")
        val ids = (1..101).map(::orderedId)
        for (path in kinds.values) {
            for ((index, id) in ids.withIndex().reversed()) mealie.addOrganizer(path, "$path $index", id)
        }
        links.saveSyncPass(pass)

        assertEquals(MealieSync.Outcome.Done, phone.portion(pass))
        val checkpoint = links.syncPass()!!
        assertEquals(ids.take(98), links.links(MealieKind.Category).map { it.mealieId }.sorted())
        assertEquals(SyncPhase.Organizers.name, checkpoint.phase)
        assertEquals(ids[97], checkpoint.position)
        assertEquals(pass.portion + 1, checkpoint.portion)
        assertTrue(links.links(MealieKind.Tag).isEmpty())

        val saved = links.links(MealieKind.Category).associate { it.mealieId to it.localId }
        var next = checkpoint
        repeat(5) {
            if (next.phase == SyncPhase.Organizers.name) {
                assertEquals(MealieSync.Outcome.Done, phone.portion(next))
                next = links.syncPass()!!
            }
        }
        assertEquals(SyncPhase.Catalog.name, next.phase)
        for (kind in kinds.keys) assertEquals(ids, links.links(kind).map { it.mealieId }.sorted())
        assertEquals(saved, links.links(MealieKind.Category).filter { it.mealieId in saved }.associate { it.mealieId to it.localId })
    }

    @Test
    fun `organizer creation at the limit defers the lookup after a conflict`() = withPhone { phone, mealie ->
        val links = phone.data.database.mealie()
        val session = phone.connection.session.value!!
        val pass = MealieSyncPass(id = "organizer-conflict", connectionId = session.connectionId ?: session.catalogConnectionId, full = true)
        val path = "/api/organizers/categories"
        for (index in 1..95) mealie.addOrganizer("categories", "Category $index", orderedId(index))
        mealie.addOrganizer("categories", "One-Pot", orderedId(96))
        phone.data.organizers.create(OrganizerKind.Category, "One Pot")
        links.saveSyncPass(pass)

        assertEquals(MealieSync.Outcome.Done, phone.portion(pass))
        assertEquals(1, mealie.requests("POST", path).size)
        assertEquals(1, mealie.requests("GET", path).size)
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Organizers.name, checkpoint.phase)
        assertEquals(pass.portion + 1, checkpoint.portion)

        assertEquals(MealieSync.Outcome.Done, phone.portion(checkpoint))
        assertEquals(1, mealie.requests("POST", path).size)
        assertEquals(2, mealie.requests("GET", path).size)
        assertEquals(96, phone.data.organizers.organizers().first().categories.size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `the missing photo of the local conflict copy waits for the next portion`() = withPhone { phone, mealie ->
        val id = mealie.addRecipe(NAME, id = orderedId(98))
        mealie.setPhoto(id, photoJpeg())
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        val recipe = phone.data.recipes.get(links.recipeLinkOf(id)!!.localId)!!
        assertTrue(!phone.data.photos.has(recipe.photo!!, PhotoSize.Full))
        phone.data.recipes.update(recipe.copy(description = "Edited on the phone"))
        mealie.timeIs(recipe.updatedAt.plusSeconds(3_600))
        mealie.change(id, "description" to "Edited on Mealie")

        val pass = links.syncPass()!!.copy(
            id = "photo-budget",
            phase = SyncPhase.Incoming.name,
            position = null,
            processed = 0,
            saved = 0,
            ratingsJson = "{}",
            completedAt = null,
        )
        links.saveSyncPass(pass)
        val known = (1..97).map(::orderedId)
        seedKnownCards(phone, pass, known)
        val updatedAt = mealie.recipe(id)!!.text("updatedAt")
        val summary = RecipeSummaryDto(id = id, slug = id, updatedAt = updatedAt)
        links.upsertCatalog(listOf(MealieCatalogEntry(pass.id, id, MealieJson.encodeToString(summary))))
        val photoPath = "/api/media/recipes/$id/images/original.webp"

        assertEquals(MealieSync.Outcome.Done, phone.portion(pass))
        assertEquals(0, mealie.requests("GET", photoPath).size)
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Incoming.name, checkpoint.phase)
        assertEquals(known.last(), checkpoint.position)
        assertEquals(97, checkpoint.processed)
        assertEquals(pass.portion + 1, checkpoint.portion)
        assertEquals("Edited on the phone", phone.data.recipes.get(recipe.id)!!.description)

        assertEquals(MealieSync.Outcome.Done, phone.portion(checkpoint))
        assertEquals(1, mealie.requests("GET", photoPath).size)
        assertEquals(98, links.syncPass()!!.processed)
        val recipes = phone.data.recipes.read(RecipeQuery())
        assertEquals("Edited on Mealie", recipes.single { it.id == recipe.id }.description)
        val copy = recipes.single { it.id != recipe.id }
        assertEquals("Edited on the phone", copy.description)
        assertTrue(phone.data.photos.has(copy.photo!!, PhotoSize.Full))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a photo download needing sign in preserves the recipe before a conflict copy`() = withPhone { phone, mealie ->
        val id = mealie.addRecipe(NAME)
        mealie.setPhoto(id, photoJpeg())
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        val link = links.recipeLinkOf(id)!!
        val recipe = phone.data.recipes.get(link.localId)!!
        val photo = checkNotNull(recipe.photo)
        val small = phone.data.photos.load(photo, PhotoSize.Small)
        assertNotNull(small)
        val download = "/api/media/recipes/$id/images/$ORIGINAL_PHOTO"
        mealie.fail(download, 401, method = "GET")
        assertEquals(small, phone.data.photos.load(photo, PhotoSize.Full))

        phone.data.recipes.update(recipe.copy(description = "Edited on the phone"))
        mealie.timeIs(recipe.updatedAt.plusSeconds(3_600))
        mealie.change(id, "description" to "Edited on Mealie")
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))

        val sync: ServerSync = phone.sync
        assertEquals(SyncPause.Authentication, sync.status.first().progress?.pause)
        assertEquals(SyncPhase.Incoming.name, links.syncPass()!!.phase)
        assertNull(links.syncPass()!!.position)
        assertEquals(link, links.recipeLinkOf(id))
        val unchanged = phone.data.recipes.read(RecipeQuery()).single()
        assertEquals("Edited on the phone", unchanged.description)
        assertEquals(photo, unchanged.photo)
        assertEquals(2, mealie.requests("GET", download).size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a forbidden photo source leaves the upload pending`() =
        outgoingPhotoFailure(403, SyncPause.Forbidden, MealieSync.Outcome.Done)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a rate limited photo source leaves the upload pending`() =
        outgoingPhotoFailure(429, SyncPause.Retry, MealieSync.Outcome.TryAgain)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `a missing photo source leaves the upload pending without treating the recipe as missing`() =
        outgoingPhotoFailure(404, SyncPause.InvalidResponse, MealieSync.Outcome.Done)

    private fun outgoingPhotoFailure(code: Int, pause: SyncPause, outcome: MealieSync.Outcome) = withPhone { phone, mealie ->
        val source = mealie.addRecipe("Photo source")
        val target = mealie.addRecipe(NAME)
        mealie.setPhoto(source, photoJpeg())
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        val photo = Photo(checkNotNull(links.recipeLinkOf(source)?.photoId))
        val targetLink = links.recipeLinkOf(target)!!
        val recipe = phone.data.recipes.get(targetLink.localId)!!
        phone.data.recipes.update(recipe.copy(photo = photo))
        val pass = outgoing(phone)
        val download = "/api/media/recipes/$source/images/$ORIGINAL_PHOTO"
        val upload = "$RECIPES/${mealie.recipe(target)!!.text("slug")}/image"
        val reads = mealie.requests("GET", "$RECIPES/$target").size
        mealie.fail(download, code, method = "GET", once = true)

        assertEquals(outcome, phone.portion(pass))
        val sync: ServerSync = phone.sync
        assertEquals(pause, sync.status.first().progress?.pause)
        assertEquals(pass.position, links.syncPass()!!.position)
        assertEquals(targetLink, links.recipeLinkOf(target))
        assertEquals(photo, phone.data.recipes.get(recipe.id)!!.photo)
        assertEquals(1, mealie.requests("GET", download).size)
        assertEquals(reads, mealie.requests("GET", "$RECIPES/$target").size)
        assertEquals(0, mealie.requests("PUT", upload).size)

        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = false, local = true))
        assertEquals(2, mealie.requests("GET", download).size)
        assertEquals(1, mealie.requests("PUT", upload).size)
        assertEquals(photo.id, links.recipeLinkOf(target)!!.photoId)
        assertNotNull(mealie.photo(target))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `outgoing photo waits for the next portion when the recipe edit uses up the time`() = withPhone { phone, mealie ->
        val source = mealie.addRecipe("Photo source")
        val target = mealie.addRecipe(NAME)
        mealie.setPhoto(source, photoJpeg())
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        val photos = phone.data.photos
        val photo = Photo(checkNotNull(links.recipeLinkOf(source)?.photoId))
        val recipe = phone.data.recipes.get(links.recipeLinkOf(target)!!.localId)!!
        assertTrue(!photos.has(photo, PhotoSize.Full))
        phone.data.recipes.update(recipe.copy(description = "Edited on the phone", photo = photo))

        val pass = outgoing(phone)
        val held = mealie.hold("$RECIPES/$target", method = "PATCH")
        val download = "/api/media/recipes/$source/images/$ORIGINAL_PHOTO"
        val upload = "$RECIPES/${mealie.recipe(target)!!.text("slug")}/image"
        val result = async { phone.portion(pass) }
        try {
            withTimeout(5_000) { while (held.waiting == 0) delay(10) }
            ShadowSystemClock.advanceBy(Duration.ofSeconds(45))
        } finally {
            held.release()
        }

        assertEquals(MealieSync.Outcome.Done, result.await())
        assertEquals(0, mealie.requests("GET", download).size)
        assertEquals(0, mealie.requests("PUT", upload).size)
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Outgoing.name, checkpoint.phase)
        assertEquals(pass.position, checkpoint.position)
        assertEquals(pass.portion + 1, checkpoint.portion)
        assertNull(links.recipeLinkOf(target)!!.photoId)

        assertEquals(MealieSync.Outcome.Done, phone.portion(checkpoint))
        assertEquals(1, mealie.requests("GET", download).size)
        assertEquals(1, mealie.requests("PUT", upload).size)
        assertEquals(photo.id, links.recipeLinkOf(target)!!.photoId)
        assertNotNull(mealie.photo(target))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `offline photo rechecks the time after waiting for a photo opened on the phone`() = withPhone { phone, mealie ->
        val first = mealie.addRecipe(NAME, id = orderedId(1))
        val second = mealie.addRecipe("Bread", id = orderedId(2))
        val jpeg = photoJpeg()
        mealie.setPhoto(first, jpeg)
        mealie.setPhoto(second, jpeg)
        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = true))
        val links = phone.data.database.mealie()
        val photos = phone.data.photos
        val firstPhoto = Photo(checkNotNull(links.recipeLinkOf(first)?.photoId))
        val secondPhoto = Photo(checkNotNull(links.recipeLinkOf(second)?.photoId))
        val original = "/api/media/recipes/$second/images/$ORIGINAL_PHOTO"
        val small = "/api/media/recipes/$second/images/$SMALL_PHOTO"
        mealie.fail(original, 404, method = "GET", once = true)
        val held = mealie.hold(original, "GET")
        val opened = async { photos.load(secondPhoto, PhotoSize.Full) }
        val pass = links.syncPass()!!.copy(full = true, phase = SyncPhase.Photos.name, position = null, completedAt = null)
        links.saveSyncPass(pass)
        val sync: ServerSync = phone.sync
        val result = try {
            withTimeout(5_000) { while (held.waiting == 0) delay(10) }
            sync.setPhotosOffline(true)
            val portion = async { phone.portion(pass) }
            withTimeout(5_000) { links.observeSyncPass().first { it?.position == first } }
            delay(500)
            assertTrue(!portion.isCompleted)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(45))
            portion
        } finally {
            held.release()
        }

        assertNull(opened.await())
        assertEquals(MealieSync.Outcome.Done, result.await())
        assertEquals(1, mealie.requests("GET", original).size)
        assertEquals(0, mealie.requests("GET", small).size)
        val checkpoint = links.syncPass()!!
        assertEquals(SyncPhase.Photos.name, checkpoint.phase)
        assertEquals(first, checkpoint.position)
        assertEquals(pass.portion + 1, checkpoint.portion)

        assertEquals(MealieSync.Outcome.Done, phone.portion(checkpoint))
        assertEquals(2, mealie.requests("GET", original).size)
        assertEquals(1, mealie.requests("GET", small).size)
        for (size in PhotoSize.entries) {
            assertEquals(1, mealie.requests("GET", "/api/media/recipes/$first/images/${if (size == PhotoSize.Full) ORIGINAL_PHOTO else SMALL_PHOTO}").size)
            assertTrue(photos.has(firstPhoto, size))
            assertTrue(photos.has(secondPhoto, size))
        }
        assertNotNull(links.syncPass()!!.completedAt)
    }

    private fun photoJpeg(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private fun orderedId(index: Int): String = "00000000-0000-4000-8000-${index.toString().padStart(12, '0')}"

    private suspend fun seedKnownCards(phone: SyncPhone, pass: MealieSyncPass, ids: List<String>) {
        val links = phone.data.database.mealie()
        val changedAt = "2026-11-23T17:30:00Z"
        val cards = ids.map { RecipeSummaryDto(id = it, slug = it, updatedAt = changedAt) }
        links.upsertCatalog(cards.map { MealieCatalogEntry(pass.id, it.id, MealieJson.encodeToString(it)) })
        links.upsertRecipeLinks(
            cards.map {
                MealieRecipeLink(
                    localId = it.id,
                    mealieId = it.id,
                    slug = it.slug,
                    serverVersion = changedAt,
                    localVersion = 0,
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

    @Test
    fun `creation looks up at most 100 names in one portion`() = withPhone { phone, mealie ->
        val localId = phone.data.recipes.add(Recipe(id = "", name = NAME))
        mealie.addRecipe(NAME)
        for (suffix in 1..100) mealie.addRecipe("$NAME ($suffix)")
        val links = phone.data.database.mealie()
        val pass = outgoing(phone)
        val before = mealie.requests.size

        assertEquals(MealieSync.Outcome.Done, phone.portion(pass))

        assertEquals(99, mealie.requests.size - before)
        assertNull(links.syncPass()!!.createLocalId)
        assertEquals(pass.position, links.syncPass()!!.position)
        assertEquals(0, mealie.requests("POST", RECIPES).size)
        assertEquals(MealieSync.Outcome.Done, phone.portion(links.syncPass()!!))
        assertEquals(1, mealie.requests("POST", RECIPES).size)
        assertNotNull(links.recipeLink(localId))
    }

    @Test
    fun `recovery counts scope verification and starts over only on explicit retry`() = withPhone { phone, mealie ->
        val pending = interruptedCreate(phone, mealie)
        repeat(101) { mealie.addRecipe("Recipe $it") }
        mealie.recipePageSizeLimit = 1
        val links = phone.data.database.mealie()
        val before = mealie.requests.size

        assertEquals(MealieSync.Outcome.Done, phone.portion(pending))

        val paused = links.syncPass()!!
        val expectedPages = (1..99).map(Int::toString)
        assertEquals(USER, mealie.requests[before].path)
        assertEquals(expectedPages, mealie.requests.drop(before + 1).map { it.url.queryParameter("page") })
        assertEquals(pending.position, paused.position)
        assertEquals(pending.createLocalId, paused.createLocalId)
        assertEquals(pending.createName, paused.createName)
        assertEquals(pending.createSince, paused.createSince)
        assertEquals(SyncPause.AmbiguousCreate.name, paused.pause)
        assertNull(links.recipeLink(pending.createLocalId!!))
        assertEquals(1, mealie.requests("POST", RECIPES).size)
        val afterPause = mealie.requests.size
        assertEquals(MealieSync.Outcome.Done, phone.portion(paused))
        assertEquals(afterPause, mealie.requests.size)

        assertEquals(MealieSync.Outcome.Done, phone.sync.run(full = false))
        assertEquals(USER, mealie.requests[afterPause].path)
        assertEquals(expectedPages, mealie.requests.drop(afterPause + 1).map { it.url.queryParameter("page") })
        val pausedAgain = links.syncPass()!!
        assertEquals(SyncPause.AmbiguousCreate.name, pausedAgain.pause)
        assertEquals(pending.createLocalId, pausedAgain.createLocalId)
        assertNull(links.recipeLink(pending.createLocalId))
        assertEquals(1, mealie.requests("POST", RECIPES).size)
    }

    @Test
    fun `recovery starts no further request after 45 seconds`() = withPhone { phone, mealie ->
        val pending = interruptedCreate(phone, mealie)
        mealie.addRecipe("Newer recipe")
        mealie.recipePageSizeLimit = 1
        val before = mealie.requests.size
        val hold = mealie.hold(RECIPES, method = "GET")

        val result = async { phone.portion(pending) }
        try {
            withTimeout(5_000) { while (hold.waiting == 0) delay(10) }
            ShadowSystemClock.advanceBy(Duration.ofSeconds(45))
        } finally {
            hold.release()
        }

        assertEquals(MealieSync.Outcome.Done, result.await())
        assertEquals(listOf(USER, RECIPES), mealie.requests.drop(before).map { it.path })
        val checkpoint = phone.data.database.mealie().syncPass()!!
        assertEquals(pending.position, checkpoint.position)
        assertEquals(pending.createLocalId, checkpoint.createLocalId)
        assertEquals(SyncPause.AmbiguousCreate.name, checkpoint.pause)
        assertEquals(1, mealie.requests("POST", RECIPES).size)
        assertNull(phone.data.database.mealie().recipeLink(pending.createLocalId!!))
    }

    @Test
    fun `a response that keeps sending bytes exceeds the call deadline and preserves recovery`() = withPhone { phone, mealie ->
        val pending = interruptedCreate(phone, mealie)
        val recipe = mealie.recipeNamed(NAME)!!
        val serverId = recipe.text("id")!!
        val path = "$RECIPES/$serverId"
        val sync: ServerSync = phone.sync
        val links = phone.data.database.mealie()
        mealie.reply(
            path,
            MockResponse.Builder()
                .addHeader("Content-Type", "application/json")
                .body(recipe.toString().padEnd(76 * 1024))
                .throttleBody(1024, 1, TimeUnit.SECONDS)
                .build(),
        )

        assertEquals(MealieSync.Outcome.TryAgain, withTimeout(55_000) { phone.portion(pending) })

        val paused = links.syncPass()!!
        assertEquals(SyncPause.Network.name, paused.pause)
        val status = withTimeout(5_000) { sync.status.first { it.progress?.pause == SyncPause.Network } }
        assertEquals(SyncPause.Network, status.progress?.pause)
        assertEquals(pending.id, paused.id)
        assertEquals(pending.portion, paused.portion)
        assertEquals(pending.position, paused.position)
        assertEquals(pending.createLocalId, paused.createLocalId)
        assertEquals(pending.createName, paused.createName)
        assertEquals(pending.createSince, paused.createSince)
        assertNull(links.recipeLink(pending.createLocalId!!))

        mealie.recover(path)
        assertEquals(MealieSync.Outcome.Done, withTimeout(5_000) { phone.portion(paused) })
        assertEquals(serverId, links.recipeLink(pending.createLocalId)!!.mealieId)
        assertEquals(1, mealie.requests("POST", RECIPES).size)
    }

    private suspend fun interruptedCreate(phone: SyncPhone, mealie: FakeMealie): MealieSyncPass {
        val localId = phone.data.recipes.add(Recipe(id = "", name = NAME))
        val pass = outgoing(phone)
        mealie.loseAnswers(RECIPES, method = "POST")
        assertEquals(MealieSync.Outcome.TryAgain, phone.portion(pass))
        val pending = phone.data.database.mealie().syncPass()!!
        assertEquals(localId, pending.createLocalId)
        assertEquals(pass.position, pending.position)
        return pending
    }

    private suspend fun outgoing(phone: SyncPhone): MealieSyncPass =
        MealieSyncPass(
            id = "outgoing",
            connectionId = phone.connection.session.value!!.let { it.connectionId ?: it.catalogConnectionId },
            full = false,
            localOnly = true,
            phase = SyncPhase.Outgoing.name,
            position = "00000000-0000-0000-0000-000000000000",
        ).also { phone.data.database.mealie().saveSyncPass(it) }

    private suspend fun SyncPhone.portion(pass: MealieSyncPass) = sync.runScheduled(pass.connectionId, pass.id, pass.portion, false, false)

    private fun withPhone(test: suspend CoroutineScope.(SyncPhone, FakeMealie) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("phone", folder.root, scope, SteppingClock()).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    test(phone, mealie)
                    assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
                }
            }
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val NAME = "Tomato soup"
        const val SECRET = "sensitive-response-marker"
        const val RECIPES = "/api/recipes"
        const val USER = "/api/users/self"
    }
}
