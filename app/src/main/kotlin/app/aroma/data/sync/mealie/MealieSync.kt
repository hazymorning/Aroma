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
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.enumOrNull
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.local.AromaDatabase
import app.aroma.data.local.MealieKind
import app.aroma.data.local.OrganizerType
import app.aroma.data.photo.PhotoStore
import app.aroma.data.photo.RemotePhotos
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.ServerSync
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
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
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Syncs with Mealie in the background, one run at a time. */
class MealieSync(
    private val context: Context,
    private val connection: MealieConnection,
    private val dataStore: DataStore<Preferences>,
    private val database: AromaDatabase,
    private val recipes: RecipeRepository,
    private val photos: PhotoStore,
    private val words: SyncWords,
    private val scope: CoroutineScope,
    private val clock: Clock,
) : ServerSync,
    RemotePhotos {
    private object Keys {
        val lastSync = longPreferencesKey("mealie_last_sync")
        val retryStep = stringPreferencesKey("mealie_retry_step")
        val lastFull = longPreferencesKey("mealie_last_full")
        val failure = stringPreferencesKey("mealie_failure")
        val refused = booleanPreferencesKey("mealie_refused")
        val photosOffline = booleanPreferencesKey("mealie_photos_offline")
    }

    private val work get() = WorkManager.getInstance(context)

    private val running = Mutex()

    /** What changed on the phone since the last run. When Aroma starts it can't know, so everything counts as changed. */
    private val changes = MutableStateFlow(SyncedTables.toSet())

    @Volatile
    private var refreshedAt = 0L

    override val status: Flow<SyncStatus> by lazy {
        combine(connection.session, dataStore.data, work.getWorkInfosForUniqueWorkFlow(WORK)) { session, prefs, runs ->
            SyncStatus(
                account = session?.let { SyncAccount(it.serverUrl, it.fullName.ifBlank { it.username }, it.serverVersion) },
                running = runs.any { it.state == WorkInfo.State.RUNNING },
                lastSynced = prefs[Keys.lastSync]?.let(Instant::ofEpochMilli),
                failure = enumOrNull<SyncFailure>(prefs[Keys.failure]) ?: SyncFailure.Refused.takeIf { prefs[Keys.refused] == true },
                photosOffline = prefs[Keys.photosOffline] == true,
            )
        }
    }

    override suspend fun find(address: String): FoundServer = connection.probe(address)

    override suspend fun connect(server: FoundServer, user: String?, secret: String) {
        if (user == null) connection.signInWithToken(server, secret) else connection.signIn(server, user, secret)
        refreshedAt = 0L
        dataStore.edit { prefs -> listOf(Keys.lastSync, Keys.lastFull, Keys.failure, Keys.retryStep).forEach { prefs.remove(it) } }
        schedule()
        syncNow()
    }

    /** Goes on when the page is left meanwhile, or Aroma would stay half connected. */
    override suspend fun disconnect(data: AfterDisconnect) =
        scope
            .async {
                stop()
                work.cancelUniqueWork(PERIODIC)
                val revoked =
                    attempt {
                        running.withLock {
                            // Later the photos that were never shown would be out of reach.
                            if (data == AfterDisconnect.KeepData && answers()) loadAllPhotos()
                            database.withTransaction {
                                if (data == AfterDisconnect.RemoveData) removeSyncedData()
                                database.mealie().forgetAll()
                            }
                            connection.end()
                        }
                    }.onFailure { schedule() }.getOrThrow()
                if (data == AfterDisconnect.RemoveData) photos.keepOnly(recipes.photoIds())
                dataStore.edit { prefs ->
                    listOf(
                        Keys.lastSync,
                        Keys.lastFull,
                        Keys.failure,
                        Keys.retryStep,
                        Keys.refused,
                        Keys.photosOffline,
                    ).forEach { prefs.remove(it) }
                }
                if (!revoked) revokeLater()
            }.await()

    /** What changed on the phone since the last run stays, as Mealie does not have it, and with it what it is filed under. */
    private suspend fun removeSyncedData() {
        val links = database.mealie()

        suspend fun removeUnchanged(kind: MealieKind, version: suspend (String) -> Long?, delete: suspend (String) -> Unit) =
            links.links(kind).filter { version(it.localId) == it.localVersion }.forEach { delete(it.localId) }

        database.recipes().delete(links.recipeLinks().map { it.localId } - links.unsentRecipes(LocalDate.now(clock)).toSet())
        val cookbooks = database.cookbooks()
        removeUnchanged(MealieKind.Cookbook, { cookbooks.get(it)?.updatedAt }, cookbooks::delete)
        val rules = cookbooks.all().mapNotNull { it.rule as? CookbookRule.Filed }
        val collectedBy = rules.flatMap { it.conditions }.flatMap { it.organizerIds }
        val organizers = database.organizers()
        for (type in OrganizerType.entries) {
            removeUnchanged(type.kind, { organizers.get(it)?.updatedAt }) {
                if (it !in collectedBy && organizers.recipeIds(it).isEmpty()) organizers.delete(it)
            }
        }
        val plan = database.mealPlan()
        removeUnchanged(MealieKind.Plan, { plan.get(it)?.updatedAt }, plan::delete)
        val shopping = database.shopping()
        val queued = links.queued().map { it.listId }
        for (link in links.links(MealieKind.List)) {
            val list = shopping.list(link.localId) ?: continue
            if (list.updatedAt == link.localVersion && link.mealieId !in queued && links.itemsAgreed(list.id)) shopping.deleteList(list.id)
        }
        val used = shopping.lists().flatMap { shopping.items(it.id) }.map { it.aisleId }
        removeUnchanged(MealieKind.Aisle, { shopping.aisle(it)?.updatedAt }, { if (it !in used) shopping.deleteAisle(it) })
    }

    /** Also takes the note back that something was refused, as the cook has seen it by then. */
    override fun syncNow() {
        scope.launch {
            attempt { dataStore.edit { it.remove(Keys.refused) } }
            enqueue(full = true)
        }
    }

    override fun stop() {
        work.cancelUniqueWork(WORK)
    }

    override suspend fun setPhotosOffline(offline: Boolean) {
        dataStore.edit { it[Keys.photosOffline] = offline }
        if (offline) syncNow()
    }

    /** Syncs now, every few hours and shortly after each change, and takes back tokens Mealie was out of reach for. */
    @OptIn(FlowPreview::class)
    fun start(): Job =
        scope.launch {
            if (connection.session.value != null) {
                schedule()
                enqueue(full = false)
            }
            database.invalidationTracker
                .createFlow(*SyncedTables.toTypedArray(), emitInitialState = false)
                .onEach { tables -> changes.update { it + tables } }
                .debounce(SETTLE_MILLIS)
                .onEach { if (connection.session.value != null) enqueue(full = false, local = true) }
                .launchIn(this)
            val revoked = attempt { connection.revokeEndedTokens() }.getOrDefault(false)
            if (!revoked) revokeLater()
        }

    /** From one period on, as a run starts right away beside it. */
    private fun schedule() {
        val request =
            PeriodicWorkRequestBuilder<MealieSyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setInitialDelay(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online())
                .setInputData(workDataOf(FULL to true))
                .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Syncs as soon as the phone is online; after a [local] change only what changed. A run under way is waited for, but
     * one that failed and waits to try again is not: this one takes over what it had to do.
     */
    private suspend fun enqueue(full: Boolean, local: Boolean = false) {
        val runs = work.getWorkInfosForUniqueWorkFlow(WORK).first()
        val running = runs.any { it.state == WorkInfo.State.RUNNING }
        val waiting = runs.filter { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
        if (local && waiting.isNotEmpty() && waiting.all { it.runAttemptCount == 0 }) return
        val takesOver = !running && waiting.isNotEmpty()
        val request =
            OneTimeWorkRequestBuilder<MealieSyncWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setInputData(workDataOf(FULL to (full || takesOver), LOCAL to local))
                .build()
        work.enqueueUniqueWork(WORK, if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, request)
    }

    private fun revokeLater() {
        val request =
            OneTimeWorkRequestBuilder<MealieRevokeWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
        work.enqueueUniqueWork(REVOKE, ExistingWorkPolicy.KEEP, request)
    }

    internal suspend fun revokeEndedTokens(): Boolean = connection.revokeEndedTokens()

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** A [local] run syncs only what changed on the phone, unless a full one is asked for or overdue. */
    suspend fun run(full: Boolean, local: Boolean = false, workId: String? = null, retry: Boolean = false): Outcome =
        running.withLock {
            if (connection.session.value == null) return Outcome.Done
            val prefs = dataStore.data.first()
            var retryStep: String? = null
            val changed = changes.getAndUpdate { emptySet() }
            try {
                // Mealie may have a new version or a new AI, and the account a new name.
                if (clock.millis() - refreshedAt >= RefreshEvery.toMillis()) {
                    connection.refresh()
                    refreshedAt = clock.millis()
                }
                val overdue = (prefs[Keys.lastFull] ?: 0L) < clock.millis() - FullAfter.toMillis()
                val round = round(full || overdue) ?: return Outcome.Done
                val steps = Step.entries.filter { !local || round.full || it.tables.any(changed::contains) }
                val other = prefs[Keys.lastSync] == null && round.isOtherMealie()
                if (other) round.links.forgetAll()
                // Only the first retry of this same full run can skip completed steps.
                val start =
                    if (retry && round.full && workId != null && !other) {
                        steps.firstOrNull { prefs[Keys.retryStep] == "$workId:$it" }
                    } else {
                        null
                    }
                // Keep edits made while waiting available to the queued local run.
                if (start != null) changes.update { it + changed }
                for (step in steps) {
                    if (start != null && step < start) continue
                    if (round.full && workId != null && step >= Step.History) retryStep = "$workId:$step"
                    when (step) {
                        Step.Organizers -> OrganizerType.entries.forEach { OrganizerSync(round, it).run() }
                        Step.Recipes -> RecipeSync(round, OrganizerLinks.read(database)).run()
                        Step.History -> HistorySync(round).run()
                        Step.Cookbooks -> CookbookSync(round, OrganizerLinks.read(database)).run()
                        Step.Plan -> PlanSync(round, round.links.sharedRecipes()).run()
                        Step.Shopping -> ShoppingSync(round, AisleSync(round).run(), round.links.sharedRecipes()).run()
                        Step.Photos -> if (prefs[Keys.photosOffline] == true) loadAllPhotos(retryOffline = true)
                    }
                }
                retryStep = null
                val now = clock.millis()
                dataStore.edit {
                    it[Keys.lastSync] = now
                    if (round.full) it[Keys.lastFull] = now
                    it.remove(Keys.retryStep)
                    it.remove(Keys.failure)
                }
                Outcome.Done
            } catch (error: Throwable) {
                changes.update { it + changed }
                val failure = failureOf(error)
                attempt {
                    dataStore.edit { prefs ->
                        prefs[Keys.failure] = failure.name
                        prefs.remove(Keys.retryStep)
                        retryStep?.let { prefs[Keys.retryStep] = it }
                    }
                }
                if (failure == SyncFailure.SignedOut) Outcome.Done else Outcome.TryAgain
            }
        }

    /** After moving to a new phone, the cook may sign in to another Mealie. What that one does not have was not deleted there. */
    private suspend fun SyncRound.isOtherMealie(): Boolean {
        val some = links.recipeLinks().take(3)
        return some.isNotEmpty() && some.all { unlessRefused { orMissing { api.recipeJson(it.mealieId) } == null } == true }
    }

    /** What a run syncs, in this order, as each refers to what comes before it. */
    private enum class Step(vararg val tables: String) {
        Organizers("organizer"),
        Recipes("recipe", "recipe_organizer"),
        History("cooked"),
        Cookbooks("cookbook"),
        Plan("meal_plan"),
        Shopping("shopping_list", "shopping_list_aisle", "shopping_item", "aisle"),
        Photos(*Recipes.tables),
    }

    enum class Outcome { Done, TryAgain }

    /** For an import, which must not take a recipe that a run takes as well. */
    internal suspend fun <T> exclusive(block: suspend (SyncRound) -> T): T =
        running.withLock { mealieCall { block(round(full = false) ?: throw AromaError.Unauthorized()) } }

    /** A run beside it would delete in Mealie what [replace] only replaces on the phone. */
    suspend fun whileStopped(replace: suspend () -> Unit) {
        stop()
        running.withLock { replace() }
    }

    private fun round(full: Boolean): SyncRound? =
        connection.session.value?.let { session ->
            SyncRound(connection.api(), session, database, recipes, photos, words, clock, full) {
                dataStore.edit { it[Keys.refused] = true }
            }
        }

    private fun failureOf(error: Throwable): SyncFailure =
        when (error.toMealieError()) {
            is AromaError.Unauthorized -> SyncFailure.SignedOut
            is AromaError.Offline, is AromaError.HostNotFound, is AromaError.Certificate, is AromaError.NotMealie -> SyncFailure.Unreachable
            is AromaError.DeviceFull -> SyncFailure.DeviceFull
            else -> SyncFailure.ServerError
        }

    private suspend fun loadAllPhotos(retryOffline: Boolean = false) {
        val ids = database.mealie().recipeLinks().mapNotNull { it.photoId }
        for (photo in (ids intersect recipes.photoIds()).map(::Photo)) {
            for (size in PhotoSize.entries) {
                if (!photos.download(photo, size) && !answers()) {
                    if (retryOffline) throw AromaError.Offline(IOException())
                    return
                }
            }
        }
    }

    /** Mealie also says that a recipe has a photo where it could not load the one of a web page. The phone then drops it. */
    override suspend fun fetch(photo: Photo, size: PhotoSize): ByteArray? {
        val link = database.mealie().recipeLinkOfPhoto(photo.id) ?: return null
        if (link.photoVersion == null) return null

        suspend fun load(file: String) = orMissing { connection.api().recipePhoto(link.mealieId, file, link.photoVersion) }
        return attempt {
            val found = (if (size == PhotoSize.Full) null else load(SMALL_PHOTO)) ?: load(ORIGINAL_PHOTO)
            if (found == null && PhotoSize.entries.none { photos.has(photo, it) }) {
                // A proxy also says so while Mealie starts, so it is asked again once Mealie answers itself.
                if (answers() && load(ORIGINAL_PHOTO) == null) database.mealie().dropPhoto(photo.id)
            }
            found?.bytes()
        }.getOrNull()
    }

    override suspend fun answers(): Boolean = attempt { connection.api().about() }.getOrNull()?.isSuccessful == true

    companion object {
        const val WORK = "mealie-sync"
        private const val PERIODIC = "mealie-sync-periodic"
        private const val REVOKE = "mealie-revoke"
        const val FULL = "full"
        const val LOCAL = "local"
        private const val PERIOD_HOURS = 6L
        private const val BACKOFF_SECONDS = 30L

        private const val SETTLE_MILLIS = 5_000L
        private val FullAfter: Duration = Duration.ofHours(6)
        private val RefreshEvery: Duration = Duration.ofHours(1)

        private val SyncedTables = Step.entries.flatMap { it.tables.asList() }.distinct()
    }
}

class MealieSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        // The last try may have failed because of a recipe deleted in Mealie, which only a full run notices.
        val full = runAttemptCount > 0 || inputData.getBoolean(MealieSync.FULL, false)
        val local = inputData.getBoolean(MealieSync.LOCAL, false)
        return when (container.mealieSync.run(full, local, id.toString(), retry = runAttemptCount == 1)) {
            MealieSync.Outcome.Done -> Result.success()
            MealieSync.Outcome.TryAgain -> Result.retry()
        }
    }
}

/** Takes back the tokens of ended sessions once Mealie is in reach again. */
class MealieRevokeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        return if (container.mealieSync.revokeEndedTokens()) Result.success() else Result.retry()
    }
}
