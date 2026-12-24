package app.aroma.data.sync.mealie

import android.content.Context
import android.net.ConnectivityManager
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Meal
import app.aroma.core.model.OrganizerKind
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncStatus
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class MealieSchedulingTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `first queued portion waits for a network and updates before a worker starts`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = checkNotNull(manager.activeNetwork)
        @Suppress("DEPRECATION")
        val networkInfo = manager.activeNetworkInfo
        val connectivity = shadowOf(manager)
        connectivity.setActiveNetworkInfo(null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("offline", folder.root, scope, SteppingClock()).use { phone ->
                    val sync: ServerSync = phone.sync
                    val server = phone.connection.probe(mealie.url)
                    sync.connectWithToken(server, mealie.token())
                    val states = sync.status.stateIn(scope, SharingStarted.Eagerly, SyncStatus())
                    val offline = withTimeoutOrNull(5_000) { states.first { it.progress?.pause?.name == "WaitingForNetwork" } }
                    assertEquals("WaitingForNetwork", offline?.progress?.pause?.name)
                    assertFalse(checkNotNull(offline).running)
                    connectivity.setActiveNetworkInfo(networkInfo)
                    connectivity.networkCallbacks.forEach { it.onAvailable(network) }
                    val waiting = withTimeout(5_000) { states.first { it.progress != null && it.progress.pause == null } }
                    assertEquals(offline.progress?.phase, waiting.progress?.phase)
                    assertFalse(waiting.running)
                }
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `saving photos offline preserves the manual pause until Continue`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val queued = WorkManager.getInstance(context).getWorkInfosByTagFlow(MealieSyncWorker::class.java.name)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("phone", folder.root, scope, SteppingClock()).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    val sync: ServerSync = phone.sync
                    val database = phone.data.database
                    val dao = database.mealie()
                    val recipeId = "00000000-0000-4000-8000-000000000001"
                    val session = checkNotNull(phone.connection.session.value)
                    val pass = MealieSyncPass(
                        id = "confirmed-pass",
                        connectionId = session.connectionId ?: session.catalogConnectionId,
                        full = true,
                        phase = SyncPhase.Catalog.name,
                        portion = 2,
                        position = recipeId,
                        listed = 1,
                    )
                    database.withTransaction {
                        dao.upsertCatalog(listOf(MealieCatalogEntry(pass.id, recipeId, """{"id":"$recipeId","slug":"confirmed-recipe","name":"Confirmed recipe"}""")))
                        dao.saveSyncPass(pass)
                    }
                    assertTrue(queued.first().isEmpty())

                    sync.stop()

                    val paused = withTimeoutOrNull(5_000) { sync.status.first { it.progress?.pause == SyncPause.Manual } }
                    assertEquals("stop() must expose the confirmed manual pause", SyncPause.Manual, paused?.progress?.pause)
                    assertEquals(pass.copy(pause = SyncPause.Manual.name), dao.syncPass()?.copy(portion = pass.portion))
                    assertTrue(queued.first().none { !it.state.isFinished })

                    sync.setPhotosOffline(true)

                    val premature = withTimeoutOrNull(1_000) { queued.first { work -> work.any { !it.state.isFinished } } }
                    assertNull("Saving photos must not schedule a paused pass", premature)
                    val withPhotos = withTimeout(5_000) { sync.status.first { it.photosOffline } }
                    assertEquals(SyncPause.Manual, withPhotos.progress?.pause)
                    assertFalse(withPhotos.running)
                    assertEquals(pass.copy(pause = SyncPause.Manual.name), dao.syncPass()?.copy(portion = pass.portion))

                    sync.syncNow()

                    val scheduled = withTimeout(5_000) { queued.first { work -> work.any { it.state == WorkInfo.State.ENQUEUED } } }
                    assertEquals(1, scheduled.count { it.state == WorkInfo.State.ENQUEUED })
                    assertEquals(pass, dao.syncPass()?.copy(portion = pass.portion))
                    val resumed = withTimeout(5_000) { sync.status.first { it.progress?.phase == SyncPhase.Catalog && it.progress.pause == null } }
                    assertEquals(1, resumed.progress?.listed)
                    assertTrue(mealie.requests("GET", "/api/recipes").isEmpty())
                }
                assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `a local recipe edit runs only outgoing without looking at the remote catalog`() =
        checkLocalPhases(SyncPhase.Outgoing)

    @Test
    fun `a local organizer edit runs only organizers`() = checkLocalPhases(SyncPhase.Organizers)

    @Test
    fun `a local plan edit runs only the plan`() = checkLocalPhases(SyncPhase.Plan)

    @Test
    fun `a local shopping edit runs only shopping`() = checkLocalPhases(SyncPhase.Shopping)

    @Test
    fun `local edits run their phases in canonical order`() =
        checkLocalPhases(SyncPhase.Organizers, SyncPhase.Outgoing, SyncPhase.Plan, SyncPhase.Shopping)

    private fun checkLocalPhases(vararg expected: SyncPhase) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val clock = SteppingClock()
        try {
            FakeMealie().use { mealie ->
                SyncPhone("local", folder.root, scope, clock).use { phone ->
                    val remoteId = mealie.addRecipe("Soup")
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    phone.run()
                    val sync: ServerSync = phone.sync
                    val dao = phone.data.database.mealie()
                    val baseline = checkNotNull(dao.syncPass())
                    val localId = checkNotNull(dao.recipeLinkOf(remoteId)).localId
                    checkNotNull(baseline.lastFullAt)
                    val before = mealie.requests.size
                    val remoteOnly = mealie.addRecipe("Remote only")

                    if (SyncPhase.Shopping in expected) phone.data.shopping.createList("Market")
                    if (SyncPhase.Plan in expected) {
                        phone.data.mealPlans.add(LocalDate.now(clock), Meal.Dinner, null, title = "Leftovers")
                    }
                    if (SyncPhase.Outgoing in expected) {
                        val recipe = checkNotNull(phone.data.recipes.get(localId))
                        phone.data.recipes.update(recipe.copy(description = "Edited on the phone"))
                    }
                    if (SyncPhase.Organizers in expected) phone.data.organizers.create(OrganizerKind.Tag, "Lunch")

                    phone.sync.runScheduled(baseline.connectionId, null, 0, full = false, local = true)
                    val phases = mutableListOf<SyncPhase>()
                    repeat(SyncPhase.entries.size + 1) {
                        val pass = checkNotNull(dao.syncPass())
                        if (pass.completedAt != null) return@repeat
                        val progress = checkNotNull(sync.status.first().progress)
                        assertNull(progress.pause)
                        phases += progress.phase
                        phone.sync.runScheduled(pass.connectionId, pass.id, pass.portion, full = false, local = false)
                    }

                    val completed = checkNotNull(dao.syncPass())
                    assertTrue(completed.localOnly)
                    assertEquals(baseline.lastFullAt, completed.lastFullAt)
                    checkNotNull(completed.completedAt)
                    assertNull(sync.status.first().progress)
                    val requests = mealie.requests.drop(before)
                    if (SyncPhase.Outgoing in expected) {
                        assertEquals("Edited on the phone", mealie.recipeNamed("Soup")?.text("description"))
                        assertTrue(requests.none { it.method == "GET" && it.path == "/api/recipes" })
                        assertNull(dao.recipeLinkOf(remoteOnly))
                    }
                    if (SyncPhase.Organizers in expected) assertTrue("Lunch" in mealie.organizerNames("tags"))
                    if (SyncPhase.Plan in expected) {
                        assertTrue(requests.any { it.method == "POST" && it.path == "/api/households/mealplans" })
                    }
                    if (SyncPhase.Shopping in expected) assertTrue("Market" in mealie.listNames)
                    assertEquals(expected.toList(), phases)
                }
                assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `replacement waits for the running portion, starts a new full pass, and fences the old work`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("replacement", folder.root, scope, SteppingClock()).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    val database = phone.data.database
                    val dao = database.mealie()
                    val session = checkNotNull(phone.connection.session.value)
                    val connectionId = session.connectionId ?: session.catalogConnectionId
                    val pass = MealieSyncPass(id = "old-pass", connectionId = connectionId, full = true, phase = SyncPhase.Catalog.name)
                    dao.saveSyncPass(pass)
                    val held = mealie.hold("/api/recipes")
                    val running = async { phone.sync.runScheduled(connectionId, pass.id, pass.portion, false, false) }
                    withTimeout(5_000) { while (held.waiting == 0) kotlinx.coroutines.yield() }
                    val entered = CompletableDeferred<Unit>()

                    val replacing =
                        async(start = CoroutineStart.UNDISPATCHED) {
                            phone.sync.withReplacement {
                                entered.complete(Unit)
                                database.withTransaction { dao.forgetAll() }
                            }
                        }

                    assertFalse(entered.isCompleted)
                    held.release()
                    running.await()
                    replacing.await()
                    assertTrue(entered.isCompleted)
                    val fresh = checkNotNull(dao.syncPass())
                    assertNotEquals(pass.id, fresh.id)
                    assertTrue(fresh.full)
                    val requests = mealie.requests.size

                    assertEquals(MealieSync.Outcome.Done, phone.sync.runScheduled(connectionId, pass.id, pass.portion, false, false))
                    assertEquals(requests, mealie.requests.size)
                }
                assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `signing in after 401 keeps the checkpoint and gives the resumed work a new name`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val work = WorkManager.getInstance(context)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            FakeMealie().use { mealie ->
                SyncPhone("signed-in", folder.root, scope, SteppingClock()).use { phone ->
                    phone.signIn(mealie.url, mealie.email, mealie.password)
                    val dao = phone.data.database.mealie()
                    val session = checkNotNull(phone.connection.session.value)
                    val connectionId = session.connectionId ?: session.catalogConnectionId
                    val pass =
                        MealieSyncPass(
                            id = "authentication-pass",
                            connectionId = connectionId,
                            full = true,
                            phase = SyncPhase.Catalog.name,
                            portion = 4,
                            position = "00000000-0000-4000-8000-000000000001",
                            listed = 7,
                        )
                    dao.saveSyncPass(pass)
                    mealie.fail("/api/recipes", 401)

                    assertEquals(MealieSync.Outcome.Done, phone.run())
                    val paused = checkNotNull(dao.syncPass())
                    assertEquals(SyncPause.Authentication.name, paused.pause)
                    mealie.recover("/api/recipes")
                    val oldName = "${MealieSync.WORK}-$connectionId-${pass.id}-${pass.portion}"
                    val oldWork =
                        OneTimeWorkRequestBuilder<MealieSyncWorker>()
                            .setInitialDelay(1, TimeUnit.DAYS)
                            .setInputData(
                                workDataOf(
                                    MealieSync.CONNECTION to connectionId,
                                    MealieSync.PASS to pass.id,
                                    MealieSync.PORTION to pass.portion,
                                ),
                            ).addTag(oldName)
                            .build()
                    work.enqueueUniqueWork(oldName, ExistingWorkPolicy.KEEP, oldWork).result.get()

                    phone.sync.connectWithToken(phone.sync.find(mealie.url), mealie.token())

                    val resumed = checkNotNull(dao.syncPass())
                    assertEquals(pass.id, resumed.id)
                    assertEquals(pass.position, resumed.position)
                    assertEquals(pass.listed, resumed.listed)
                    assertEquals(pass.portion + 1, resumed.portion)
                    assertNull(resumed.pause)
                    val newName = "${MealieSync.WORK}-$connectionId-${pass.id}-${pass.portion + 1}"
                    assertEquals(1, work.getWorkInfosByTag(newName).get().count { !it.state.isFinished })
                }
                assertTrue(mealie.problems.joinToString(), mealie.problems.isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }
}
