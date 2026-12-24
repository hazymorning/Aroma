package app.aroma.data.sync.mealie

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncScopeChanged
import app.aroma.testing.FakeMealie
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import mockwebserver3.MockResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowSystemClock
import retrofit2.HttpException
import java.io.File
import java.time.Duration
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class MealieConnectionScopeTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
    private val store = SessionStore(dataStore, PlainCipher)
    private val data = LocalData()
    private val mealie = FakeMealie()
    private val connection: MealieConnection =
        MealieConnection(store, MealieClientFactory("Aroma-Test") { connection.credentials() }, "Test")
    private val sync =
        MealieSync(context, connection, dataStore, data.database, data.recipes, data.photos, TestWords, scope, data.clock)
    private val serverSync: ServerSync = sync
    private val links = data.database.mealie()

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    @After
    fun tearDown() {
        scope.cancel()
        data.close()
        mealie.close()
    }

    @Test
    fun `moving the same database keeps the checkpoint and rejects another database`() = runBlocking {
        val id = mealie.addRecipe("Soup")
        val original = serverSync.find(mealie.url)
        serverSync.connectWithToken(original, mealie.token())
        sync.run(full = true)
        val link = checkNotNull(links.recipeLinkOf(id))
        val checkpoint = checkNotNull(links.syncPass()).copy(
            completedAt = null,
            phase = SyncPhase.Incoming.name,
            position = id,
            pause = SyncPause.Manual.name,
        )
        links.saveSyncPass(checkpoint)
        val initial = checkNotNull(store.load())
        FakeMealie().use { moved ->
            val server = serverSync.find(moved.url).copy(movingFrom = original.address)
            val refused = runCatching { serverSync.connectWithToken(server, moved.token()) }
            assertTrue(refused.exceptionOrNull() is SyncScopeChanged)
            assertEquals(initial, store.load())
            moved.addRecipe("Soup", id = id)
            val ordinary = runCatching { serverSync.connectWithToken(server.copy(movingFrom = null), moved.token()) }
            assertTrue(ordinary.exceptionOrNull() is SyncScopeChanged)
            assertEquals(initial, store.load())
            serverSync.connect(server, moved.email, moved.password)
            assertEquals(server.address, store.load()?.serverUrl)
            assertEquals(initial.connectionId, store.load()?.connectionId)
            assertEquals(checkpoint, links.syncPass())
            assertEquals(link, links.recipeLinkOf(id))
            connection.verifyScope()
            serverSync.connectWithToken(original.copy(movingFrom = moved.url), mealie.token())
            assertEquals(initial.serverUrl, store.load()?.serverUrl)
            assertEquals(checkpoint, links.syncPass())
        }
    }

    @Test
    fun `signing in as a different user on the same server keeps the active session`() =
        runBlocking {
            val server = sync.find(mealie.url)
            store.save(Session(server.address, mealie.token(), userId = "previous-user", username = "Previous user"))
            connection.restore()
            val before = checkNotNull(connection.session.value)
            val id = checkNotNull(before.connectionId)
            assertEquals(id, UUID.fromString(id).toString())
            assertNull(before.groupId)
            assertEquals(before, store.load())
            connection.restore()
            assertEquals(before, connection.session.value)

            val result = runCatching { sync.connect(server, mealie.email, mealie.password) }

            assertTrue("Aroma requires disconnecting before switching users", result.exceptionOrNull() is SyncScopeChanged)
            assertEquals(before, connection.session.value)
            assertEquals(before, store.load())
            assertTrue(mealie.requests.none { it.path == "/api/users/api-tokens" })
        }

    @Test
    fun `signing in again keeps the connection id until disconnect`() =
        runBlocking {
            val server = sync.find(mealie.url)
            sync.connectWithToken(server, mealie.token())
            val initial = checkNotNull(store.load())
            val id = checkNotNull(initial.connectionId)
            assertNotNull(initial.groupId)
            connection.verifyScope()

            val newToken = mealie.token()
            sync.connectWithToken(server, newToken)
            val renewed = checkNotNull(store.load())
            assertEquals(id, renewed.connectionId)
            assertEquals(initial.groupId, renewed.groupId)
            assertEquals(newToken, renewed.token)

            sync.disconnect(AfterDisconnect.KeepData)
            assertNull(store.load())
            assertNull(connection.session.value)
            sync.connectWithToken(server, mealie.token())
            assertNotEquals(id, checkNotNull(store.load()?.connectionId))
        }

    @Test
    fun `scope verification saves the group of a restored session`() =
        runBlocking {
            val before = restoreLegacySession()

            connection.verifyScope()

            val saved = checkNotNull(store.load())
            assertNotNull(saved.groupId)
            assertEquals(before.copy(groupId = saved.groupId), saved)
            connection.restore()
            assertEquals(saved, connection.session.value)
        }

    @Test
    fun `a restored session saves its first group during sync`() =
        runBlocking {
            val before = restoreLegacySession()

            sync.run(full = true)

            val saved = checkNotNull(store.load())
            assertNotNull(saved.groupId)
            assertEquals(before.connectionId, saved.connectionId)
            assertNotNull(data.database.mealie().syncPass()?.completedAt)
        }

    @Test
    fun `signing in after a 401 saves the legacy session group and resumes the same pass`() =
        runBlocking {
            val server = sync.find(mealie.url)
            val before = restoreLegacySession(token = "expired-token")
            val links = data.database.mealie()
            sync.run(full = true)
            val paused = checkNotNull(links.syncPass())
            assertEquals(SyncPause.Authentication.name, paused.pause)
            assertNull(store.load()?.groupId)

            sync.connect(server, mealie.email, mealie.password)
            sync.run(full = true)

            val saved = checkNotNull(store.load())
            assertNotNull(saved.groupId)
            assertEquals(before.connectionId, saved.connectionId)
            val completed = checkNotNull(links.syncPass())
            assertEquals(paused.id, completed.id)
            assertNotNull(completed.completedAt)
        }

    @Test
    fun `a group change blocks a local outgoing portion and manual resume until reconnect`() = runBlocking {
        val remoteId = mealie.addRecipe("Soup")
        val server = serverSync.find(mealie.url)
        serverSync.connectWithToken(server, mealie.token())
        sync.run(full = true)
        val baseline = checkNotNull(links.syncPass())
        assertNotNull(baseline.completedAt)
        val link = checkNotNull(links.recipeLinkOf(remoteId))
        val local = checkNotNull(data.recipes.get(link.localId))
        data.recipes.update(local.copy(description = "Edited locally"))
        sync.runScheduled(baseline.connectionId, null, 0, full = false, local = true)
        val outgoing = checkNotNull(links.syncPass())
        assertTrue(outgoing.localOnly)
        assertEquals(SyncPhase.Outgoing.name, outgoing.phase)

        changeGroup()
        val before = mealie.requests.size
        runPortion(outgoing)
        assertEquals(outgoing.copy(pause = "ScopeChanged"), links.syncPass())
        assertEquals(listOf("/api/users/self"), mealie.requests.drop(before).map { it.path })

        sync.run(full = false)
        assertEquals(outgoing.copy(pause = "ScopeChanged"), links.syncPass())
        assertEquals(listOf("/api/users/self"), mealie.requests.drop(before).map { it.path })
        assertEquals(link, links.recipeLink(link.localId))
        assertEquals("Edited locally", data.recipes.get(link.localId)?.description)

        serverSync.disconnect(AfterDisconnect.KeepData)
        serverSync.connectWithToken(server, mealie.token())
        sync.run(full = true)
        val completed = checkNotNull(links.syncPass())
        assertNotEquals(outgoing.connectionId, completed.connectionId)
        assertEquals("other-group", store.load()?.groupId)
        assertNotNull(completed.completedAt)
    }

    @Test
    fun `a group change between portions blocks shopping and preserves its position`() = runBlocking {
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        data.shopping.createList("Market")
        repeat(SyncPhase.Shopping.ordinal) { runPortion(checkNotNull(links.syncPass())) }
        val shopping = checkNotNull(links.syncPass())
        assertEquals(SyncPhase.Shopping.name, shopping.phase)

        changeGroup()
        val before = mealie.requests.size
        runPortion(shopping)

        assertEquals(shopping.copy(pause = "ScopeChanged"), links.syncPass())
        assertEquals("ScopeChanged", serverSync.status.first().progress?.pause?.name)
        assertEquals(listOf("/api/users/self"), mealie.requests.drop(before).map { it.path })
        assertTrue("Market" !in mealie.listNames)

        mealie.recover("/api/users/self")
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        assertEquals(shopping.copy(portion = shopping.portion + 1), links.syncPass())
    }

    @Test
    fun `an outgoing 404 after a group change keeps the edited recipe and its link`() = runBlocking {
        val remoteId = mealie.addRecipe("Soup")
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        sync.run(full = true)
        val baseline = checkNotNull(links.syncPass())
        val link = checkNotNull(links.recipeLinkOf(remoteId))
        val local = checkNotNull(data.recipes.get(link.localId))
        data.recipes.update(local.copy(description = "Edited locally"))
        val edited = data.recipes.get(local.id)
        sync.runScheduled(baseline.connectionId, null, 0, full = false, local = true)
        val outgoing = checkNotNull(links.syncPass()).copy(position = "00000000-0000-0000-0000-000000000000")
        links.saveSyncPass(outgoing)
        assertEquals(SyncPhase.Outgoing.name, outgoing.phase)
        val path = "/api/recipes/$remoteId"
        mealie.fail(path, 404)
        val hold = mealie.hold(path, method = "GET")
        val before = mealie.requests.size

        val result = async { runPortion(outgoing) }
        try {
            withTimeout(5_000) { while (hold.waiting == 0) delay(10) }
            changeGroup()
        } finally {
            hold.release()
        }
        result.await()

        assertEquals(link, links.recipeLink(local.id))
        assertEquals(edited, data.recipes.get(local.id))
        assertEquals(outgoing.copy(pause = "ScopeChanged"), links.syncPass())
        assertEquals(
            listOf("GET" to "/api/users/self", "PATCH" to path, "GET" to path, "GET" to "/api/users/self"),
            mealie.requests.drop(before).map { it.method to it.path },
        )
    }

    @Test
    fun `a changed group blocks scope verification and signing in again`() =
        runBlocking {
            val server = sync.find(mealie.url)
            store.save(Session(server.address, mealie.token(), userId = mealie.userId, username = mealie.email, groupId = "previous-group"))
            connection.restore()
            val before = connection.session.value

            assertTrue(runCatching { connection.verifyScope() }.exceptionOrNull() is SyncScopeChanged)
            assertTrue(mealie.requests.any { it.path == "/api/users/self" })
            val result = runCatching { sync.connectWithToken(server, mealie.token()) }
            assertTrue(result.exceptionOrNull() is SyncScopeChanged)
            assertEquals(before, connection.session.value)
            assertEquals(before, store.load())
        }

    @Test
    fun `refresh throws on a changed group before requesting group settings`() = runBlocking {
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        val session = connection.session.value
        changeGroup()
        val before = mealie.requests.size

        assertTrue(runCatching { connection.refresh() }.exceptionOrNull() is SyncScopeChanged)
        assertEquals(session, store.load())
        assertEquals(listOf("/api/users/self"), mealie.requests.drop(before).map { it.path })
    }

    @Test
    fun `scope verification and refresh preserve the HTTP response`() = runBlocking {
        connection.signInWithToken(connection.probe(mealie.url), mealie.token())
        for (code in listOf(401, 403, 429)) {
            mealie.fail("/api/users/self", code, retryAfter = "120")
            for (read in listOf(connection::verifyScope, connection::refresh)) {
                val failure = runCatching { read() }.exceptionOrNull()
                assertEquals(failure.toString(), code, (failure as? HttpException)?.code())
                assertEquals("120", (failure as? HttpException)?.response()?.headers()?.get("Retry-After"))
            }
        }
    }

    @Test
    fun `refresh preserves Retry-After from server and group settings`() = runBlocking {
        connection.signInWithToken(connection.probe(mealie.url), mealie.token())
        for (path in listOf("/api/app/about", "/api/groups/self")) {
            mealie.fail(path, 429, retryAfter = "120", once = true)
            val failure = runCatching { connection.refresh() }.exceptionOrNull() as HttpException
            assertEquals(429, failure.code())
            assertEquals("120", failure.response()?.headers()?.get("Retry-After"))
        }
    }

    @Test
    fun `scope 403 remains forbidden and scope 429 delays the same checkpoint`() = runBlocking {
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        val pass = checkNotNull(links.syncPass()).copy(phase = SyncPhase.Catalog.name, page = 2)
        links.saveSyncPass(pass)
        mealie.fail("/api/users/self", 403)
        runPortion(pass)
        assertEquals(pass.copy(pause = SyncPause.Forbidden.name), links.syncPass())

        links.saveSyncPass(pass)
        mealie.fail("/api/users/self", 429, retryAfter = "120")
        assertEquals(MealieSync.Outcome.Done, sync.runScheduled(pass.connectionId, pass.id, pass.portion, true, false))
        val retry = checkNotNull(links.syncPass())
        assertTrue(checkNotNull(retry.retryAt) > data.clock.millis())
        assertEquals(pass.copy(pause = SyncPause.Retry.name, portion = pass.portion + 1, retryAt = retry.retryAt), retry)
    }

    @Test
    fun `failed boundary check logs the requested page and only its duration`() = runBlocking {
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        val pass = checkNotNull(links.syncPass()).copy(full = false, phase = SyncPhase.Catalog.name, page = 4)
        links.saveSyncPass(pass)
        val user = mealie.hold("/api/users/self")
        val page = mealie.hold("/api/recipes")
        mealie.reply("/api/recipes", MockResponse.Builder().code(202).body("{\"private-body\":").build())
        val result = async { runPortion(pass) }
        try {
            withTimeout(5_000) { while (user.waiting == 0) delay(10) }
            ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
            user.release()
            withTimeout(5_000) { while (page.waiting == 0) delay(10) }
            ShadowSystemClock.advanceBy(Duration.ofMillis(17))
        } finally {
            user.release()
            page.release()
        }
        result.await()

        val log = ShadowLog.getLogsForTag("AromaMealieSync").single { "pass=${pass.id} " in it.msg }
        assertTrue(log.msg, "page=3 position=null ms=17 stage=decode http=202" in log.msg)
        assertTrue(log.msg, "private-body" !in log.msg && mealie.url !in log.msg && "Bearer" !in log.msg)
        assertNull(log.throwable)
    }

    @Test
    fun `failed card log identifies the requested recipe rather than the checkpoint`() = runBlocking {
        serverSync.connectWithToken(serverSync.find(mealie.url), mealie.token())
        val pass = checkNotNull(links.syncPass()).copy(phase = SyncPhase.Incoming.name, ratingsJson = "{}")
        val id = "00000000-0000-4000-8000-000000000042"
        links.upsertCatalog(listOf(MealieCatalogEntry(pass.id, id, """{"id":"$id","slug":"soup","name":"Soup"}""")))
        links.saveSyncPass(pass)
        mealie.fail("/api/recipes/$id", 403)
        runPortion(pass)
        val log = ShadowLog.getLogsForTag("AromaMealieSync").single { "pass=${pass.id} " in it.msg }
        assertTrue(log.msg, "page=null position=$id " in log.msg)
        assertTrue(log.msg, "stage=request http=403" in log.msg)
        assertNull(links.syncPass()?.position)
    }

    @Test
    fun `a user response without a group id still loads`() {
        val user = MealieJson.decodeFromString(UserDto.serializer(), """{"id":"u1","username":"mara"}""")
        assertEquals("u1", user.id)
        assertNull(user.groupId)
    }

    private suspend fun restoreLegacySession(token: String = mealie.token()): Session {
        store.save(Session(mealie.url, token, userId = mealie.userId, username = mealie.email))
        connection.restore()
        return checkNotNull(connection.session.value)
    }

    private fun changeGroup() =
        mealie.replyWithObject(
            "/api/users/self",
            buildJsonObject {
                put("id", mealie.userId)
                put("username", mealie.email)
                put("groupId", "other-group")
            },
        )

    private suspend fun runPortion(pass: MealieSyncPass) {
        assertEquals(MealieSync.Outcome.Done, sync.runScheduled(pass.connectionId, pass.id, pass.portion, pass.full, local = false))
    }
}
