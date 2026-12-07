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
import app.aroma.appContainer
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.enumOrNull
import app.aroma.data.AromaError
import app.aroma.data.attempt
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
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Mealie sync: connection, background runs and status. Steps run in dependency order and runs never overlap; each
 * row is written with its link in one transaction, so an interrupted run loses nothing and the next one resumes.
 */
class MealieSync(
    private val context: Context,
    private val connection: MealieConnection,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val words: SyncWords,
    /** App scope, so a run can be requested from anywhere. */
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

    /** One run at a time, also when a requested and a periodic run start together. */
    private val running = Mutex()

    /** Tables changed on the phone since a run last took them; all at first, as a new process can't know. */
    private val changes = MutableStateFlow(SyncedTables.toSet())

    /** When the last run refreshed the connection; zero to refresh at the next run. */
    @Volatile
    private var refreshedAt = 0L

    override val status: Flow<SyncStatus> by lazy {
        combine(connection.session, dataStore.data, work.getWorkInfosForUniqueWorkFlow(WORK)) { session, prefs, runs ->
            SyncStatus(
                account = session?.let { SyncAccount(it.serverUrl, it.fullName.ifBlank { it.username }, it.serverVersion) },
                running = runs.any { it.state == WorkInfo.State.RUNNING },
                lastSynced = prefs[Keys.lastSync]?.let(Instant::ofEpochMilli),
                failure = enumOrNull<SyncFailure>(prefs[Keys.failure]),
                photosOffline = prefs[Keys.photosOffline] == true,
            )
        }
    }

    override suspend fun find(address: String): FoundServer = connection.probe(address)

    override suspend fun connect(server: FoundServer, username: String, password: String) {
        connection.signIn(server, username, password)
        connected()
    }

    override suspend fun connectWithToken(server: FoundServer, token: String) {
        connection.signInWithToken(server, token)
        connected()
    }

    /** Starts an immediate full run to merge local data with Mealie's. */
    private suspend fun connected() {
        refreshedAt = 0L
        dataStore.edit { prefs -> listOf(Keys.lastSync, Keys.lastFull, Keys.failure).forEach { prefs.remove(it) } }
        schedule()
        syncNow()
    }

    /** Finishes in the app's scope, so leaving the page while photos load never leaves Aroma half connected. */
    override suspend fun disconnect(data: AfterDisconnect) =
        scope
            .async {
                stop()
                work.cancelUniqueWork(PERIODIC)
                running.withLock {
                    // Photos never shown can't be loaded once the links are gone, so kept recipes get theirs now, if Mealie answers.
                    if (data == AfterDisconnect.KeepData && attempt { connection.api().about() }.isSuccess) loadAllPhotos()
                    database.withTransaction {
                        if (data == AfterDisconnect.RemoveData) removeSyncedData()
                        database.mealie().forgetAll()
                    }
                }
                if (data == AfterDisconnect.RemoveData) photos.keepOnly(recipes.photoIds())
                dataStore.edit { prefs ->
                    listOf(Keys.lastSync, Keys.lastFull, Keys.failure, Keys.photosOffline).forEach { prefs.remove(it) }
                }
                if (!connection.end()) revokeLater()
            }.await()

    /** Deletes local data linked to Mealie, except what changed since the last sync, which would otherwise be lost. */
    private suspend fun removeSyncedData() {
        val links = database.mealie()
        val recipes = database.recipes()
        for (link in links.recipeLinks()) {
            val row = recipes.recipe(link.localId) ?: continue
            if (row.updatedAt == link.localVersion && row.photoId == link.photoId) recipes.delete(row.id)
        }
        val organizers = database.organizers()
        for (kind in MealieOrganizerKinds) {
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
     * Schedules periodic runs, runs once now, and again after local changes settle. Revokes the tokens of sessions
     * that ended while Mealie was out of reach.
     */
    @OptIn(FlowPreview::class)
    fun start(): Job =
        scope.launch {
            connection.restore()
            if (connection.session.value != null) {
                schedule()
                enqueue(full = false)
            }
            // Watch even while disconnected, so a later connection also sends changes.
            database.invalidationTracker
                .createFlow(*SyncedTables.toTypedArray(), emitInitialState = false)
                .onEach { tables -> changes.update { it + tables } }
                .debounce(SETTLE_MILLIS)
                .onEach { if (connection.session.value != null) enqueue(full = false, local = true) }
                .launchIn(this)
            if (!connection.revokeEndedTokens()) revokeLater()
        }

    private fun schedule() {
        val request =
            PeriodicWorkRequestBuilder<MealieSyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online())
                .setInputData(workDataOf(FULL to true))
                .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Enqueues a run for when online; a [local] one syncs only the steps whose tables changed. A waiting run absorbs a
     * local request, as it takes all changes when it starts; otherwise another run is appended, for changes made meanwhile.
     */
    private suspend fun enqueue(full: Boolean, local: Boolean = false) {
        val request =
            OneTimeWorkRequestBuilder<MealieSyncWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setInputData(workDataOf(FULL to full, LOCAL to local))
                .build()
        val waiting = work.getWorkInfosForUniqueWorkFlow(WORK).first()
        if (local && waiting.any { it.state == WorkInfo.State.ENQUEUED }) return
        work.enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** Retries revoking whenever online, until every server of an ended session has answered. */
    private fun revokeLater() {
        val request =
            OneTimeWorkRequestBuilder<MealieRevokeWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
        work.enqueueUniqueWork(REVOKE, ExistingWorkPolicy.KEEP, request)
    }

    /** Revokes the tokens of ended sessions; false while one waits for its server. */
    internal suspend fun revokeEndedTokens(): Boolean = connection.revokeEndedTokens()

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * One sync, full if asked or overdue; a [local] run that is not full syncs only the steps whose tables changed.
     * A failure is stored for the settings screen.
     */
    suspend fun run(full: Boolean, local: Boolean = false): Outcome =
        running.withLock {
            val session = connection.session.value ?: return Outcome.Done
            val prefs = dataStore.data.first()
            val stale = (prefs[Keys.lastFull] ?: 0L) < clock.millis() - FullAfter.toMillis()
            val round = SyncRound(connection.api(), session, database, recipes, photos, words, clock, full || stale)
            val changed = changes.getAndUpdate { emptySet() }
            val steps = if (local && !round.full) Step.entries.filter { step -> step.tables.any(changed::contains) } else Step.entries
            try {
                // Picks up renames, upgrades and a newly set up AI, which are rare.
                if (clock.millis() - refreshedAt >= RefreshEvery.toMillis()) {
                    connection.refresh()
                    refreshedAt = clock.millis()
                }
                if (Step.Organizers in steps) OrganizerSync(round).run() else round.organizers = OrganizerLinks.read(round)
                if (Step.Recipes in steps) RecipeSync(round).run()
                if (Step.History in steps) HistorySync(round).run()
                if (Step.Cookbooks in steps) CookbookSync(round).run()
                if (Step.Plan in steps) PlanSync(round).run()
                if (Step.Shopping in steps) ShoppingSync(round).run()
                if (Step.Recipes in steps && prefs[Keys.photosOffline] == true) loadAllPhotos()
                val now = clock.millis()
                dataStore.edit {
                    it[Keys.lastSync] = now
                    if (round.full) it[Keys.lastFull] = now
                    it.remove(Keys.failure)
                }
                Outcome.Done
            } catch (error: CancellationException) {
                changes.update { it + changed }
                throw error
            } catch (error: Throwable) {
                changes.update { it + changed }
                val failure = failureOf(error)
                dataStore.edit { it[Keys.failure] = failure.name }
                if (failure == SyncFailure.SignedOut) Outcome.Done else Outcome.TryAgain
            }
        }

    /** The steps of a run in order, as each refers to the ones before, with the tables whose changes they send. */
    private enum class Step(vararg val tables: String) {
        Organizers("organizer"),
        Recipes("recipe", "recipe_organizer"),
        History("cooked"),
        Cookbooks("cookbook", "cookbook_recipe"),
        Plan("meal_plan"),
        Shopping("shopping_list", "shopping_list_aisle", "shopping_item", "aisle"),
    }

    enum class Outcome { Done, TryAgain }

    /** Runs [block] with no sync running, e.g. so an import and a run can't both take the same recipe. */
    internal suspend fun <T> exclusive(block: suspend () -> T): T = running.withLock { block() }

    private fun failureOf(error: Throwable): SyncFailure =
        when (error.toAromaError()) {
            is AromaError.Unauthorized -> SyncFailure.SignedOut
            is AromaError.Offline, is AromaError.HostNotFound, is AromaError.Certificate, is AromaError.NotMealie -> SyncFailure.Unreachable
            else -> SyncFailure.ServerError
        }

    /** Downloads missing Mealie photos in both sizes. */
    private suspend fun loadAllPhotos() {
        for (link in database.mealie().recipeLinks()) {
            currentCoroutineContext().ensureActive()
            val photo = link.photoId?.let(::Photo) ?: continue
            PhotoSize.entries.forEach { size -> if (!photos.has(photo, size)) photos.load(photo, size) }
        }
    }

    /** Loads a Mealie photo on first display, in the rendition closest to [size]. */
    override suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray? {
        if (connection.session.value == null) return null
        val link = database.mealie().recipeLinkOfPhoto(photo.id) ?: return null
        if (link.photoVersion == null) return null
        return try {
            connection
                .api()
                .recipePhoto(link.mealieId, if (size == PhotoSize.Full) ORIGINAL_PHOTO else SMALL_PHOTO)
                .use { it.bytes() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Unreachable; retried the next time the photo is shown.
            null
        }
    }

    companion object {
        const val WORK = "mealie-sync"
        private const val PERIODIC = "mealie-sync-periodic"
        private const val REVOKE = "mealie-revoke"
        const val FULL = "full"
        const val LOCAL = "local"
        private const val PERIOD_HOURS = 6L
        private const val BACKOFF_SECONDS = 30L

        /** Debounce for local changes, so a burst of edits triggers one run. */
        private const val SETTLE_MILLIS = 5_000L

        /** Max time between full runs. */
        private val FullAfter: Duration = Duration.ofHours(6)

        private val RefreshEvery: Duration = Duration.ofHours(1)

        private val SyncedTables = Step.entries.flatMap { it.tables.asList() }
    }
}

class MealieSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        val full = inputData.getBoolean(MealieSync.FULL, false)
        val local = inputData.getBoolean(MealieSync.LOCAL, false)
        return when (container.mealieSync.run(full, local)) {
            MealieSync.Outcome.Done -> Result.success()
            MealieSync.Outcome.TryAgain -> Result.retry()
        }
    }
}

/** Revokes the tokens of sessions that ended while Mealie was out of reach. */
class MealieRevokeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        return if (container.mealieSync.revokeEndedTokens()) Result.success() else Result.retry()
    }
}
