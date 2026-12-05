package app.aroma.data.sync.mealie

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.aroma.AromaApplication
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.data.local.AromaDatabase
import app.aroma.data.photo.PhotoStore
import app.aroma.data.photo.RemotePhotos
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncStatus
import app.aroma.data.toAromaError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Keeps the phone's data in step with the user's Mealie: connecting and disconnecting, the runs of the
 * sync in the background, and how they go.
 *
 * A run goes through organizers, recipes, the history of what was cooked, cookbooks, the plan and the
 * shopping lists, in that order, as each names things of the one before. It runs some seconds after
 * the phone's data changed, when a network comes back with something still to send, every few hours,
 * and when the user asks. Runs never overlap, and each thing is kept with its link in one transaction,
 * so a run that is stopped, or cut short, loses nothing: the next one goes on from where it stood.
 */
class MealieSync(
    private val context: Context,
    private val connection: MealieConnection,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val words: () -> SyncWords,
    /** The app's own scope, for asking for a run from anywhere. */
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.systemUTC(),
) : ServerSync,
    RemotePhotos {
    private object Keys {
        val lastSync = longPreferencesKey("mealie_last_sync")
        val lastFull = longPreferencesKey("mealie_last_full")
        val failure = stringPreferencesKey("mealie_failure")
        val photosOffline = booleanPreferencesKey("mealie_photos_offline")
    }

    private val work get() = WorkManager.getInstance(context)

    /** One run at a time, also where a run asked for and a periodic one meet. */
    private val running = Mutex()

    override val status: Flow<SyncStatus> by lazy {
        combine(connection.session, dataStore.data, work.getWorkInfosForUniqueWorkFlow(WORK)) { session, prefs, runs ->
            SyncStatus(
                account = session?.let { SyncAccount(it.serverUrl, it.fullName.ifBlank { it.username }, it.serverVersion) },
                running = runs.any { it.state == WorkInfo.State.RUNNING },
                lastSynced = prefs[Keys.lastSync]?.let(Instant::ofEpochMilli),
                failure = prefs[Keys.failure]?.let { name -> SyncFailure.entries.firstOrNull { it.name == name } },
                photosOffline = prefs[Keys.photosOffline] == true,
            )
        }
    }

    override suspend fun find(address: String): FoundServer =
        connection.probe(address).let { FoundServer(it.url, it.version, it.allowPasswordLogin) }

    override suspend fun connect(server: FoundServer, username: String, password: String) {
        connection.signIn(ServerInfo(server.address, server.version, server.passwordSignIn), username, password)
        connected()
    }

    override suspend fun connectWithToken(server: FoundServer, token: String) {
        connection.signInWithToken(ServerInfo(server.address, server.version, server.passwordSignIn), token)
        connected()
    }

    /** A new connection joins the phone's data with Mealie's in a full run, at once. */
    private suspend fun connected() {
        dataStore.edit { prefs -> listOf(Keys.lastSync, Keys.lastFull, Keys.failure).forEach { prefs.remove(it) } }
        schedule()
        syncNow()
    }

    override suspend fun disconnect(data: AfterDisconnect) {
        stop()
        work.cancelUniqueWork(PERIODIC)
        running.withLock {
            database.withTransaction {
                if (data == AfterDisconnect.RemoveData) removeMealiesData()
                database.mealie().forgetAll()
            }
        }
        if (data == AfterDisconnect.RemoveData) photos.keepOnly(recipes.photoIds())
        dataStore.edit { prefs -> listOf(Keys.lastSync, Keys.lastFull, Keys.failure, Keys.photosOffline).forEach { prefs.remove(it) } }
        connection.end()
    }

    /**
     * Removes from the phone what is Mealie's too: every recipe, organizer, cookbook, meal, list and
     * aisle linked to it, as the two last agreed on it. What the phone changed since, and has not sent
     * yet, is the phone's own: it stays.
     */
    private suspend fun removeMealiesData() {
        val links = database.mealie()
        val recipes = database.recipes()
        for (link in links.recipeLinks()) {
            val row = recipes.recipe(link.localId) ?: continue
            if (row.updatedAt == link.localVersion && row.photoId == link.photoId) recipes.delete(row.id)
        }
        val organizers = database.organizers()
        for (kind in OrganizerKinds) {
            val byId = organizers.all(kind.organizerType()).associateBy { it.id }
            links.links(kind).filter { byId[it.localId]?.updatedAt == it.localVersion }.forEach { organizers.delete(it.localId) }
        }
        val cookbooks = database.cookbooks()
        links.links(MealieKind.Cookbook).filter { cookbooks.get(it.localId)?.updatedAt == it.localVersion }.forEach {
            cookbooks.delete(it.localId)
        }
        val plan = database.mealPlan()
        links.links(MealieKind.Plan).filter { plan.get(it.localId)?.updatedAt == it.localVersion }.forEach { plan.delete(it.localId) }
        val shopping = database.shopping()
        val queued = links.queued().mapTo(mutableSetOf()) { it.listId }
        for (link in links.links(MealieKind.List)) {
            val list = shopping.list(link.localId) ?: continue
            val items = links.itemLinks(list.id).associateBy { it.localId }
            val agreed =
                list.updatedAt == link.localVersion &&
                    link.mealieId !in queued &&
                    shopping.items(list.id).all { items[it.id]?.localVersion == it.updatedAt }
            if (agreed) shopping.deleteList(list.id)
        }
        links.links(MealieKind.Aisle).filter { shopping.aisle(it.localId)?.updatedAt == it.localVersion }.forEach {
            shopping.deleteAisle(it.localId)
        }
    }

    override fun syncNow() {
        scope.launch { enqueue(full = true) }
    }

    override fun stop() {
        work.cancelUniqueWork(WORK)
    }

    override suspend fun setPhotosOffline(offline: Boolean) {
        dataStore.edit { it[Keys.photosOffline] = offline }
        if (offline) syncNow()
    }

    /**
     * Starts what keeps the phone in step while it is connected: a run every few hours, one now, and
     * one some seconds after the phone's data changes.
     */
    @OptIn(FlowPreview::class)
    fun start(): Job =
        scope.launch {
            connection.restore()
            if (connection.session.value != null) {
                schedule()
                enqueue(full = false)
            }
            // Watched from the start: a connection made later sends what changes from then on as well.
            database.invalidationTracker
                .createFlow(*WATCHED, emitInitialState = false)
                .debounce(SETTLE_MILLIS)
                .onEach { if (connection.session.value != null) enqueue(full = false) }
                .launchIn(this)
        }

    /** Plans the periodic runs. */
    private fun schedule() {
        val request =
            PeriodicWorkRequestBuilder<MealieSyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online())
                .setInputData(workDataOf(FULL to true))
                .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Asks for a run, once a network is there. A run waiting already takes this one in; one under way
     * gets one more after it, for what changed while it ran.
     */
    private suspend fun enqueue(full: Boolean) {
        val request =
            OneTimeWorkRequestBuilder<MealieSyncWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setInputData(workDataOf(FULL to full))
                .build()
        val waiting = work.getWorkInfosForUniqueWorkFlow(WORK).first()
        if (!full && waiting.any { it.state == WorkInfo.State.ENQUEUED }) return
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * One run: [full] where asked for, or where the last full one is a while ago. What went wrong is
     * noted for the settings to show; whether trying again later may help.
     */
    suspend fun run(full: Boolean): Outcome =
        running.withLock {
            val session = connection.session.value ?: return Outcome.Done
            val prefs = dataStore.data.first()
            val stale = (prefs[Keys.lastFull] ?: 0L) < clock.millis() - FULL_AFTER.toMillis()
            val round = SyncRound(connection.api(), session, database, recipes, photos, words(), clock, full || stale)
            try {
                connection.revokeEndedTokens()
                connection.refresh()
                OrganizerSync(round).run()
                RecipeSync(round).run()
                HistorySync(round).run()
                CookbookSync(round).run()
                PlanSync(round).run()
                ShoppingSync(round).run()
                if (prefs[Keys.photosOffline] == true) loadAllPhotos()
                val now = clock.millis()
                dataStore.edit {
                    it[Keys.lastSync] = now
                    if (round.full) it[Keys.lastFull] = now
                    it.remove(Keys.failure)
                }
                Outcome.Done
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val failure = failureOf(error)
                dataStore.edit { it[Keys.failure] = failure.name }
                if (failure == SyncFailure.SignedOut) Outcome.Done else Outcome.TryAgain
            }
        }

    /** How a run ended: done, as far as it goes, or to be tried again in a while. */
    enum class Outcome { Done, TryAgain }

    /** Runs [block] while no run does, as an import taking a recipe of Mealie's onto the phone, which a run would take too. */
    internal suspend fun <T> exclusive(block: suspend () -> T): T = running.withLock { block() }

    private fun failureOf(error: Throwable): SyncFailure {
        if (signedOut(error)) return SyncFailure.SignedOut
        return when (error.toAromaError()) {
            is AromaError.Offline, is AromaError.HostNotFound, is AromaError.Certificate, is AromaError.NotMealie -> SyncFailure.Unreachable
            else -> SyncFailure.ServerError
        }
    }

    /** Loads every photo of Mealie's the phone has not loaded yet, in both sizes. */
    private suspend fun loadAllPhotos() {
        for (link in database.mealie().recipeLinks()) {
            currentCoroutineContext().ensureActive()
            val photo = link.photoId?.let(::Photo) ?: continue
            PhotoSize.entries.forEach { size -> if (!photos.has(photo, size)) photos.load(photo, size) }
        }
    }

    /** A photo of Mealie's, loaded when the phone first shows it: the file Mealie keeps closest to [size]. */
    override suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray? {
        if (connection.session.value == null) return null
        val link = database.mealie().recipeLinkOfPhoto(photo.id) ?: return null
        if (link.photoVersion == null) return null
        return try {
            connection
                .api()
                .recipePhoto(link.mealieId, if (size == PhotoSize.Full) ORIGINAL else SMALL)
                .use { it.bytes() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Out of reach now: the photo comes when it is shown again.
            null
        }
    }

    companion object {
        const val WORK = "mealie-sync"
        private const val PERIODIC = "mealie-sync-periodic"
        const val FULL = "full"
        private const val PERIOD_HOURS = 6L
        private const val BACKOFF_SECONDS = 30L

        /** How long the phone's data stays unchanged before a run sends what changed. */
        private const val SETTLE_MILLIS = 5_000L

        /** A run reads all of Mealie's recipes again at least this often. */
        private val FULL_AFTER: Duration = Duration.ofHours(6)
        private const val ORIGINAL = "original.webp"
        private const val SMALL = "min-original.webp"

        /** The tables whose changes a run sends. */
        private val WATCHED =
            arrayOf(
                "recipe",
                "organizer",
                "recipe_organizer",
                "cooked",
                "cookbook",
                "cookbook_recipe",
                "meal_plan",
                "shopping_list",
                "shopping_list_aisle",
                "shopping_item",
                "aisle",
            )
    }
}

/** Runs the sync with Mealie once; see [MealieSync.run]. */
class MealieSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AromaApplication).container
        container.ready()
        return when (container.mealieSync.run(full = inputData.getBoolean(MealieSync.FULL, false))) {
            MealieSync.Outcome.Done -> Result.success()
            MealieSync.Outcome.TryAgain -> Result.retry()
        }
    }
}
