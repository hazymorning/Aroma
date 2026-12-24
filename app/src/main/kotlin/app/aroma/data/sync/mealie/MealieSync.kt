package app.aroma.data.sync.mealie

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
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
import androidx.work.await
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
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncProgress
import app.aroma.data.sync.SyncScopeChanged
import app.aroma.data.sync.SyncStatus
import app.aroma.data.sync.SyncStopReason
import app.aroma.data.toAromaError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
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
    private val links get() = database.mealie()

    /** One run at a time, also when a requested and a periodic run start together. */
    private val running = Mutex()

    // A pause must be durable while a portion still holds running in a network call.
    private val scheduling = Mutex()
    private var disconnecting = false

    /** When the last run refreshed the connection; zero to refresh at the next run. */
    @Volatile
    private var refreshedAt = 0L

    override val status: Flow<SyncStatus> by lazy {
        combine(
            connection.session,
            dataStore.data,
            links.observeSyncPass(),
            work.getWorkInfosByTagFlow(PORTIONS),
            networkAvailable(),
        ) { session, prefs, pass, runs, online ->
            val matching = pass?.takeIf { session != null && it.connectionId == session.syncId }
            val active = matching?.takeIf { it.completedAt == null }
            val portion = active?.let { current ->
                val matches = runs.filter { current.workName in it.tags }
                matches.firstOrNull { !it.state.isFinished }
                    ?: matches.firstOrNull { Build.VERSION.SDK_INT >= 31 && it.stopReason != WorkInfo.STOP_REASON_NOT_STOPPED }
                    ?: matches.firstOrNull { it.state == WorkInfo.State.CANCELLED }
            }
            val progress = active?.let {
                SyncProgress(
                    it.syncPhase, it.listed, it.processed, it.saved, it.estimated, it.syncPause,
                    deferred = it.deferred, added = it.added, updated = it.updated, unchanged = it.unchanged,
                )
                    .withPortionWork(portion, online = online)
            }
            val pause = progress?.pause
            SyncStatus(
                account = session?.let { SyncAccount(it.serverUrl, it.fullName.ifBlank { it.username }, it.serverVersion) },
                running = portion?.state == WorkInfo.State.RUNNING && pause !in BlockingPauses,
                lastSynced = (matching?.lastSuccessfulAt ?: prefs[Keys.lastSync])?.let(Instant::ofEpochMilli),
                failure = when (pause) {
                    SyncPause.Network -> SyncFailure.Unreachable
                    SyncPause.Authentication -> SyncFailure.SignedOut
                    SyncPause.Retry, SyncPause.Forbidden, SyncPause.InvalidResponse, SyncPause.AmbiguousCreate -> SyncFailure.ServerError
                    else -> if (matching == null) enumOrNull<SyncFailure>(prefs[Keys.failure]) else null
                },
                photosOffline = prefs[Keys.photosOffline] == true,
                progress = progress,
            )
        }
    }

    private fun networkAvailable(): Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                synchronized(this) { trySend(true) }
            }

            override fun onLost(network: Network) {
                synchronized(this) { trySend(false) }
            }
        }
        synchronized(callback) {
            manager.registerDefaultNetworkCallback(callback)
            trySend(manager.activeNetwork != null)
        }
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }

    override suspend fun find(address: String): FoundServer = connection.probe(address)

    override suspend fun connect(server: FoundServer, username: String, password: String) = running.withLock {
        val previous = connection.session.value?.syncId
        connected(connection.signIn(server, username, password, knownRecipe(server)), previous)
    }

    override suspend fun connectWithToken(server: FoundServer, token: String) = running.withLock {
        val previous = connection.session.value?.syncId
        connected(connection.signInWithToken(server, token, knownRecipe(server)), previous)
    }

    private suspend fun knownRecipe(server: FoundServer): String? {
        if (server.movingFrom == null || server.movingFrom == server.address) return null
        return links.recipeLinksAfter(null, 1).firstOrNull()?.mealieId
            ?: links.syncPass()?.let { links.catalogAfter(it.id, null, 1).firstOrNull()?.id }
    }

    /** Starts an immediate full run to merge local data with Mealie's. */
    private suspend fun connected(session: Session, previous: String?) {
        refreshedAt = 0L
        if (previous != session.syncId) {
            dataStore.edit { prefs -> listOf(Keys.lastSync, Keys.lastFull, Keys.failure).forEach { prefs.remove(it) } }
        }
        attempt { request(full = true, signedIn = true) }
        attempt { schedule(session.syncId) }
    }

    /** Finishes in the app's scope, so leaving the page while photos load never leaves Aroma half connected. */
    override suspend fun disconnect(data: AfterDisconnect) =
        scope
            .async {
                try {
                    scheduling.withLock {
                        disconnecting = true
                        pauseCurrent()
                        work.cancelUniqueWork(PERIODIC).await()
                    }
                    running.withLock {
                        // Photos never shown can't be loaded once the links are gone.
                        if (data == AfterDisconnect.KeepData && attempt { connection.api().about() }.isSuccess) loadAllPhotos()
                        database.withTransaction {
                            if (data == AfterDisconnect.RemoveData) removeSyncedData()
                            links.forgetAll()
                        }
                        if (data == AfterDisconnect.RemoveData) photos.keepOnly(recipes.photoIds())
                        dataStore.edit { prefs ->
                            listOf(Keys.lastSync, Keys.lastFull, Keys.failure, Keys.photosOffline).forEach { prefs.remove(it) }
                        }
                        if (!connection.end()) revokeLater()
                    }
                } finally {
                    scheduling.withLock { disconnecting = false }
                }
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
        scope.launch { attempt { request(full = true, manual = true) } }
    }

    override fun stop() {
        scope.launch { attempt { scheduling.withLock { pauseCurrent() } } }
    }

    private suspend fun pauseCurrent() {
        val session = connection.session.value ?: return
        database.withTransaction {
            val pass = links.syncPass()?.takeIf { it.belongsTo(session) && it.completedAt == null }
            if (pass != null && pass.syncPause != SyncPause.Manual && pass.syncPause != SyncPause.ScopeChanged) {
                links.saveSyncPass(pass.copy(connectionId = session.syncId, portion = pass.portion + 1, pause = SyncPause.Manual.name))
            }
        }
        work.cancelAllWorkByTag(connectionTag(session.syncId)).await()
        work.cancelUniqueWork(WORK).await()
    }

    override suspend fun setPhotosOffline(offline: Boolean) {
        dataStore.edit { it[Keys.photosOffline] = offline }
        if (offline) scope.launch { attempt { request(full = true) } }
    }

    /**
     * Schedules periodic runs, runs once now, and again after local changes settle. Revokes the tokens of sessions
     * that ended while Mealie was out of reach.
     */
    @OptIn(FlowPreview::class)
    fun start(): Job =
        scope.launch {
            connection.restore()
            connection.session.value?.let { session ->
                attempt { request(full = false, connectionId = session.syncId) }
                attempt { schedule(session.syncId) }
            }
            // Watch even while disconnected, so a later connection also sends changes.
            database.invalidationTracker
                .createFlow(*SyncedTables, emitInitialState = false)
                .debounce(SETTLE_MILLIS)
                .onEach { attempt<Unit> { if (connection.session.value != null && hasLocalWork()) request(full = false, local = true) } }
                .launchIn(this)
            if (!connection.revokeEndedTokens()) revokeLater()
        }

    private suspend fun schedule(connectionId: String) {
        val request =
            PeriodicWorkRequestBuilder<MealieSyncWorker>(PERIOD_HOURS, TimeUnit.HOURS)
                .setConstraints(online())
                .setInputData(workDataOf(CONNECTION to connectionId, FULL to true))
                .build()
        work.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request).await()
    }

    private suspend fun request(
        full: Boolean,
        local: Boolean = false,
        manual: Boolean = false,
        signedIn: Boolean = false,
        connectionId: String? = null,
        enqueue: Boolean = true,
    ): MealieSyncPass? = scheduling.withLock { requestLocked(full, local, manual, signedIn, connectionId, enqueue) }

    private suspend fun requestLocked(
        full: Boolean,
        local: Boolean,
        manual: Boolean,
        signedIn: Boolean,
        connectionId: String?,
        enqueue: Boolean,
    ): MealieSyncPass? {
        val session = connection.session.value ?: return null
        if (disconnecting || (connectionId != null && session.syncId != connectionId)) return null
        val prefs = dataStore.data.first()
        val pass = database.withTransaction {
            val saved = links.syncPass()?.takeIf { it.belongsTo(session) }
            val current = saved?.takeIf { it.completedAt == null }
            val next = if (current == null) {
                val lastFull = saved?.lastFullAt ?: prefs[Keys.lastFull]
                val stale = lastFull == null || lastFull < clock.millis() - FullAfter.toMillis()
                links.clearCatalog()
                newPass(session.syncId, full || stale, local && !full && !stale, saved, prefs)
            } else {
                val pause = current.syncPause
                val resume = (signedIn && (pause == SyncPause.Authentication || pause == SyncPause.ScopeChanged)) ||
                    (manual && pause in ManualResumes)
                val waitingForServer = resume && current.retryAt?.let { it > clock.millis() } == true
                current.copy(
                    connectionId = session.syncId,
                    portion = current.portion + if (resume) 1 else 0,
                    pendingFull = current.pendingFull || (full && (!current.full || current.localOnly) && !resume),
                    pendingLocal = current.pendingLocal || local,
                    pause = when {
                        waitingForServer -> SyncPause.Retry.name
                        resume -> null
                        else -> current.pause
                    },
                    retryAt = current.retryAt.takeIf { !resume || waitingForServer },
                )
            }
            if (next != current) links.saveSyncPass(next)
            next
        }
        if (enqueue) enqueuePortion(pass)
        return pass
    }

    /** Replaces local data between portions and starts a new full pass after the replacement commits. */
    internal suspend fun withReplacement(onCommitted: () -> Unit = {}, replace: suspend () -> Unit) =
        running.withLock {
            scheduling.withLock {
                val pass =
                    database.withTransaction {
                        replace()
                        requestLocked(
                            full = true,
                            local = false,
                            manual = false,
                            signedIn = false,
                            connectionId = null,
                            enqueue = false,
                        )
                    }
                onCommitted()
                pass?.let { attempt { enqueuePortion(it) } }
            }
        }

    private suspend fun newPass(
        connectionId: String,
        full: Boolean,
        local: Boolean,
        previous: MealieSyncPass?,
        prefs: Preferences? = null,
    ): MealieSyncPass {
        val pass = MealieSyncPass(
            id = UUID.randomUUID().toString(),
            connectionId = connectionId,
            full = full,
            localOnly = local,
            lastSuccessfulAt = previous?.lastSuccessfulAt ?: prefs?.get(Keys.lastSync),
            lastFullAt = previous?.lastFullAt ?: prefs?.get(Keys.lastFull),
        )
        return selectPhase(pass) ?: pass.copy(completedAt = clock.millis())
    }

    private suspend fun enqueuePortion(pass: MealieSyncPass) {
        if (pass.completedAt != null || pass.syncPause in BlockingPauses) return
        val delay = pass.retryAt?.let { (it - clock.millis()).coerceAtLeast(0) } ?: 0
        val request =
            OneTimeWorkRequestBuilder<MealieSyncWorker>()
                .setConstraints(online())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(CONNECTION to pass.connectionId, PASS to pass.id, PORTION to pass.portion))
                .addTag(PORTIONS)
                .addTag(connectionTag(pass.connectionId))
                .addTag(pass.workName)
                .build()
        work.enqueueUniqueWork(pass.workName, ExistingWorkPolicy.KEEP, request).await()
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
    suspend fun run(full: Boolean, local: Boolean = false): Outcome {
        var pass = request(full, local, manual = true, enqueue = false) ?: return Outcome.Done
        while (pass.completedAt == null && pass.syncPause !in BlockingPauses) {
            if (executePortion(pass.connectionId, pass.id, pass.portion) == Outcome.TryAgain) return Outcome.TryAgain
            val next = links.syncPass()?.takeIf { it.connectionId == pass.connectionId } ?: break
            if (next.samePortion(pass)) break
            pass = next
        }
        return Outcome.Done
    }

    internal suspend fun runScheduled(
        connectionId: String?,
        id: String?,
        portion: Int,
        full: Boolean,
        local: Boolean,
        stopReason: (() -> Int?)? = null,
    ): Outcome {
        if (connection.session.value == null) connection.restore()
        if (id == null) {
            request(full, local, connectionId = connectionId)
            return Outcome.Done
        }
        if (connectionId == null) return Outcome.Done
        val outcome = executePortion(connectionId, id, portion, stopReason)
        if (outcome == Outcome.Done) scheduling.withLock {
            val current = links.syncPass()
            if (!disconnecting && connection.session.value?.syncId == connectionId && current?.connectionId == connectionId) {
                enqueuePortion(current)
            }
        }
        return outcome
    }

    private suspend fun executePortion(
        connectionId: String,
        id: String,
        portion: Int,
        stopReason: (() -> Int?)? = null,
    ): Outcome = running.withLock {
        val session = connection.session.value?.takeIf { it.syncId == connectionId } ?: return@withLock Outcome.Done
        val pass = scheduling.withLock scheduled@{
            if (disconnecting) return@scheduled null
            database.withTransaction {
                val current = links.syncPass()?.takeIf {
                    it.connectionId == connectionId && it.id == id && it.portion == portion &&
                        it.completedAt == null && it.syncPause !in BlockingPauses
                } ?: return@withTransaction null
                if (current.retryAt?.let { it > clock.millis() } == true) return@withTransaction current
                val ready = current.copy(pause = null, retryAt = null)
                val selected = selectPhase(ready)
                if (selected == null) finishPass(ready)
                else if (selected != current) links.saveSyncPass(selected)
                selected
            }
        } ?: return@withLock Outcome.Done
        if (pass.retryAt != null) return@withLock Outcome.TryAgain

        val started = SystemClock.elapsedRealtime()
        val trace = MealiePortionTrace()
        val round = SyncRound(connection.api(), session, database, recipes, photos, words, clock, pass.full)
        var operations = 0
        fun take() = SystemClock.elapsedRealtime() - started < PORTION_MILLIS && operations++ < PORTION_OPERATIONS
        try {
            val finished = withContext(requestTrace.asContextElement(trace)) { executePhase(round, pass, ::take) }
            database.withTransaction {
                val current = links.syncPass()?.takeIf { it.samePortion(pass) } ?: return@withTransaction
                if (current.syncPause in BlockingPauses) return@withTransaction
                val next = if (finished) null else selectPhase(current)
                if (next == null) finishPass(current) else links.saveSyncPass(next.copy(portion = current.portion + 1))
            }
            logPortion(pass, started)
            Outcome.Done
        } catch (error: CancellationException) {
            logPortion(pass, started, error, stopReason?.invoke(), trace.last?.takeIf { it.ended == null })
            withContext(NonCancellable) { markPause(pass, SyncPause.Android) }
            throw error
        } catch (error: Exception) {
            logPortion(pass, started, error, request = trace.last)
            val pause = pauseFor(error)
            val retryAt = if (pause == SyncPause.Retry) retryAfter(error) else null
            val recorded = markPause(pass, pause, retryAt)
            if (recorded && pause in RetryPauses && retryAt == null) Outcome.TryAgain else Outcome.Done
        }
    }

    private suspend fun executePhase(round: SyncRound, pass: MealieSyncPass, take: () -> Boolean): Boolean {
        if (!take()) return false
        if (pass.syncPhase == SyncPhase.Organizers && clock.millis() - refreshedAt >= RefreshEvery.toMillis()) {
            connection.refresh()
            refreshedAt = clock.millis()
        } else {
            connection.verifyScope()
        }
        requestTrace.get()?.last = null
        when (pass.syncPhase) {
            SyncPhase.Organizers -> {
                if (OrganizerSync(round, pass, take, connection).runPortion()) advance(pass, SyncPhase.Catalog)
            }
            SyncPhase.Catalog, SyncPhase.Incoming, SyncPhase.Missing, SyncPhase.Outgoing, SyncPhase.Ratings -> {
                round.organizers = OrganizerLinks.read(round)
                RecipeSync(round).runPortion(pass, take, connection::verifyScope)
            }
            SyncPhase.History -> {
                HistorySync(round).run()
                advance(pass, SyncPhase.Cookbooks)
            }
            SyncPhase.Cookbooks -> {
                CookbookSync(round).run()
                advance(pass, SyncPhase.Plan)
            }
            SyncPhase.Plan -> {
                PlanSync(round).run()
                advance(pass, SyncPhase.Shopping)
            }
            SyncPhase.Shopping -> {
                ShoppingSync(round).run()
                advance(pass, SyncPhase.Photos)
            }
            SyncPhase.Photos -> return dataStore.data.first()[Keys.photosOffline] != true || loadPhotoPortion(round.api, pass, take)
        }
        return false
    }

    private suspend fun advance(pass: MealieSyncPass, phase: SyncPhase) = database.withTransaction {
        val current = currentPortion(pass)
        links.saveSyncPass(current.copy(phase = phase.name, position = null, page = 1))
    }

    private suspend fun currentPortion(pass: MealieSyncPass): MealieSyncPass =
        links.syncPass()?.takeIf { it.samePortion(pass) && it.pause == null }
            ?: throw CancellationException("Mealie sync portion was replaced or paused")

    private suspend fun finishPass(pass: MealieSyncPass) {
        val now = clock.millis()
        val completed = pass.copy(completedAt = now, lastSuccessfulAt = now, lastFullAt = if (pass.full && !pass.localOnly) now else pass.lastFullAt)
        links.clearCatalog()
        val next = if (pass.pendingFull || (pass.pendingLocal && hasLocalWork())) {
            newPass(pass.connectionId, pass.pendingFull, !pass.pendingFull, completed)
        } else completed
        links.saveSyncPass(next)
    }

    private suspend fun markPause(pass: MealieSyncPass, pause: SyncPause, retryAt: Long? = null): Boolean = database.withTransaction {
        val current = links.syncPass()?.takeIf { it.samePortion(pass) && it.pause == null } ?: return@withTransaction false
        // A Retry-After delay belongs to a new job; the completed job must not block KEEP for that job.
        val portion = if (retryAt == null) current.portion else current.portion + 1
        links.saveSyncPass(current.copy(pause = pause.name, retryAt = retryAt, portion = portion))
        true
    }

    enum class Outcome { Done, TryAgain }

    /** Runs [block] with no sync running, e.g. so an import and a run can't both take the same recipe. */
    internal suspend fun <T> exclusive(block: suspend () -> T): T = running.withLock { block() }

    private fun pauseFor(error: Exception): SyncPause {
        if (error is AmbiguousRecipeCreate) return SyncPause.AmbiguousCreate
        if (error is SyncScopeChanged) return SyncPause.ScopeChanged
        if (error is MealieBodyTransfer) {
            when (error.code) {
                401 -> return SyncPause.Authentication
                403 -> return SyncPause.Forbidden
                429 -> return SyncPause.Retry
            }
        }
        return when (val failure = error.toAromaError()) {
            is AromaError.Unauthorized -> SyncPause.Authentication
            is AromaError.Forbidden -> SyncPause.Forbidden
            is AromaError.FileFailed, is AromaError.DeviceFull -> SyncPause.Storage
            is AromaError.Offline, is AromaError.HostNotFound, is AromaError.Certificate -> SyncPause.Network
            is AromaError.Server -> if (failure.code == 429 || failure.code in 500..599) SyncPause.Retry else SyncPause.InvalidResponse
            else -> SyncPause.InvalidResponse
        }
    }

    private fun retryAfter(error: Exception): Long? {
        val value = when (error) {
            is HttpException -> error.response()?.headers()?.get("Retry-After")
            is MealieBodyTransfer -> error.retryAfter
            else -> null
        }?.trim() ?: return null
        val now = clock.instant()
        return runCatching {
            val seconds = value.toLongOrNull()
            val retry = if (seconds != null) now.plusSeconds(seconds) else ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            retry.toEpochMilli().takeIf { it > now.toEpochMilli() }
        }.getOrNull()
    }

    private fun logPortion(
        pass: MealieSyncPass,
        started: Long,
        error: Exception? = null,
        stopReason: Int? = null,
        request: MealieRequestTrace? = null,
    ) {
        val failure = when (error) {
            is AromaError.Offline, is AromaError.NotMealie -> error.cause ?: error
            else -> error
        }
        val http = when (failure) {
            is MealieBodyTransfer -> failure.code
            is HttpException -> failure.code()
            is AromaError.Server -> failure.code
            is IllegalArgumentException, is AromaError.PhotoUnreadable, is CancellationException -> request?.code
            else -> null
        }
        val stage = when (failure) {
            null -> "checkpoint"
            is CancellationException -> "cancelled"
            is MealieBodyTransfer -> "transfer"
            is IllegalArgumentException, is AromaError.PhotoUnreadable -> "decode"
            else -> if (http != null || error != null && pauseFor(error) == SyncPause.Network) "request" else "phase"
        }
        val stop = stopReason?.let { " stop=$it" }.orEmpty()
        val original = if (failure is MealieBodyTransfer) failure.cause ?: failure else failure
        val failedRequest = request?.takeUnless { stage == "phase" }
        val page = if (error == null) pass.page else failedRequest?.page
        val position = if (error == null) pass.position?.takeIf(::isUuid4) else failedRequest?.id
        val elapsed = (failedRequest?.ended ?: SystemClock.elapsedRealtime()) - (failedRequest?.started ?: started)
        Log.d(LOG_TAG, "pass=${pass.id} portion=${pass.portion} phase=${pass.phase} page=$page " +
            "position=$position ms=$elapsed " +
            "stage=$stage http=$http error=${original?.javaClass?.simpleName}$stop")
    }

    private suspend fun hasLocalWork(): Boolean = database.recipes().findIds(DirtyKinds).isNotEmpty()

    private suspend fun selectPhase(pass: MealieSyncPass): MealieSyncPass? {
        if (!pass.localOnly) return pass
        val current = pass.syncPhase
        if (current == SyncPhase.Organizers && (pass.page > 1 || pass.position != null)) return pass
        val phase = if (pass.createLocalId != null) SyncPhase.Outgoing else {
            database.recipes().findIds(DirtyKinds).mapNotNull { kind ->
                when (kind) {
                    "Category", "Tag", "Tool" -> SyncPhase.Organizers
                    "Outgoing" -> SyncPhase.Outgoing
                    "Ratings" -> SyncPhase.Ratings
                    "Cooked" -> SyncPhase.History
                    "Cookbook" -> SyncPhase.Cookbooks
                    "Plan" -> SyncPhase.Plan
                    "List", "Aisle" -> SyncPhase.Shopping
                    else -> null
                }
            }.filter { it >= current }.minOrNull() ?: return null
        }
        return if (phase == current) pass.copy(full = false)
        else pass.copy(full = false, phase = phase.name, position = null, page = 1)
    }

    private suspend fun loadPhotoPortion(api: MealieApi, pass: MealieSyncPass, take: () -> Boolean): Boolean {
        val entries = links.recipeLinks().filter { it.photoVersion != null && it.photoId != null }.sortedBy { it.mealieId }
        for (entry in entries) {
            if (pass.position?.let { entry.mealieId <= it } == true) continue
            if (!take()) return false
            val photo = Photo(checkNotNull(entry.photoId))
            for (size in PhotoSize.entries) {
                currentCoroutineContext().ensureActive()
                if (photos.has(photo, size)) continue
                var exhausted = false
                val result = photos.loadWithResult(photo, size) {
                    if (!take()) {
                        exhausted = true
                        return@loadWithResult null
                    }
                    orMissing { downloadPhoto(api, entry.mealieId, size) }
                }
                if (exhausted) return false
                when (result) {
                    null, PhotoStore.PutResult.Saved -> Unit
                    PhotoStore.PutResult.Unreadable -> throw AromaError.PhotoUnreadable()
                    PhotoStore.PutResult.WriteFailed -> throw AromaError.FileFailed()
                }
            }
            database.withTransaction { links.saveSyncPass(currentPortion(pass).copy(position = entry.mealieId)) }
        }
        return true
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
        val link = photoLink(photo) ?: return null
        return try {
            downloadPhoto(connection.api(), link.mealieId, size)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Unreachable; retried the next time the photo is shown.
            null
        }
    }

    override suspend fun fetchForSync(photo: Photo, size: PhotoSize, beforeFetch: () -> Unit): ByteArray? {
        val link = photoLink(photo) ?: return null
        val api = connection.api()
        beforeFetch()
        return downloadPhoto(api, link.mealieId, size)
    }

    private suspend fun photoLink(photo: Photo): MealieRecipeLink? =
        if (connection.session.value == null) null else links.recipeLinkOfPhoto(photo.id)?.takeIf { it.photoVersion != null }

    private suspend fun downloadPhoto(api: MealieApi, recipeId: String, size: PhotoSize): ByteArray =
        api.recipePhoto(recipeId, if (size == PhotoSize.Full) ORIGINAL_PHOTO else SMALL_PHOTO).use { it.bytes() }

    private val Session.syncId get() = connectionId ?: catalogConnectionId

    private fun MealieSyncPass.belongsTo(session: Session) = connectionId == session.syncId || connectionId == session.catalogConnectionId

    private val MealieSyncPass.syncPhase get() = enumOrNull<SyncPhase>(phase) ?: SyncPhase.Organizers
    private val MealieSyncPass.syncPause get() = enumOrNull<SyncPause>(pause)
    private val MealieSyncPass.workName get() = "${connectionTag(connectionId)}-$id-$portion"

    private fun MealieSyncPass.samePortion(other: MealieSyncPass) =
        connectionId == other.connectionId && id == other.id && portion == other.portion

    private fun connectionTag(connectionId: String) = "$WORK-$connectionId"

    companion object {
        const val WORK = "mealie-sync"
        private const val PERIODIC = "mealie-sync-periodic"
        private const val REVOKE = "mealie-revoke"
        const val FULL = "full"
        const val LOCAL = "local"
        internal const val CONNECTION = "connection"
        internal const val PASS = "pass"
        internal const val PORTION = "portion"
        private const val PORTIONS = "mealie-sync-portions"
        private const val LOG_TAG = "AromaMealieSync"
        private const val PERIOD_HOURS = 6L
        private const val BACKOFF_SECONDS = 30L
        private const val PORTION_MILLIS = 45_000L
        private const val PORTION_OPERATIONS = 100

        /** Debounce for local changes, so a burst of edits triggers one run. */
        private const val SETTLE_MILLIS = 5_000L

        /** Max time between full runs. */
        private val FullAfter: Duration = Duration.ofHours(6)

        private val RefreshEvery: Duration = Duration.ofHours(1)

        private val RetryPauses = setOf(SyncPause.Network, SyncPause.Retry)
        private val ManualResumes =
            setOf(SyncPause.Manual, SyncPause.Forbidden, SyncPause.InvalidResponse, SyncPause.Storage, SyncPause.AmbiguousCreate)
        private val BlockingPauses = ManualResumes + SyncPause.Authentication + SyncPause.ScopeChanged
        private val SyncedTables = arrayOf(
            "recipe", "recipe_organizer", "organizer", "cooked", "cookbook", "cookbook_recipe", "meal_plan",
            "shopping_list", "shopping_list_aisle", "shopping_item", "aisle", "mealie_queue",
        )
        private val DirtyKinds = SimpleSQLiteQuery(
            """
            WITH local_versions AS (
                SELECT id, type AS kind, updatedAt AS version FROM organizer
                UNION ALL SELECT id, 'Cookbook', updatedAt FROM cookbook
                UNION ALL SELECT id, 'Plan', updatedAt FROM meal_plan
                    WHERE recipeId IS NULL OR recipeId IN (SELECT localId FROM mealie_recipe)
                UNION ALL SELECT id, 'List', updatedAt FROM shopping_list
                UNION ALL SELECT id, 'Aisle', updatedAt FROM aisle
                UNION ALL SELECT id, 'Cooked', cookedAt FROM cooked WHERE recipeId IN (SELECT localId FROM mealie_recipe)
            )
            SELECT 'Outgoing' FROM recipe r LEFT JOIN mealie_recipe l ON l.localId = r.id
                WHERE (l.localId IS NULL OR r.updatedAt != l.localVersion OR r.photoId IS NOT l.photoId)
                AND NOT EXISTS (SELECT 1 FROM mealie_restored_local h WHERE h.localId = r.id AND h.version = r.updatedAt)
            UNION SELECT 'Outgoing' FROM mealie_recipe WHERE localId NOT IN (SELECT id FROM recipe)
            UNION SELECT 'Ratings' FROM recipe r JOIN mealie_recipe l ON l.localId = r.id
                WHERE r.rating IS NOT l.rating OR r.favorite != l.favorite
            UNION SELECT v.kind FROM local_versions v LEFT JOIN mealie_link l ON l.localId = v.id AND l.kind = v.kind
                WHERE l.localId IS NULL OR l.localVersion != v.version
            UNION SELECT l.kind FROM mealie_link l WHERE NOT EXISTS (
                SELECT 1 FROM local_versions v WHERE v.id = l.localId AND v.kind = l.kind
            )
            UNION SELECT 'List' FROM shopping_item i LEFT JOIN mealie_item l ON l.localId = i.id
                WHERE l.localId IS NULL OR i.updatedAt != l.localVersion
            UNION SELECT 'List' FROM mealie_item WHERE localId NOT IN (SELECT id FROM shopping_item)
            UNION SELECT 'List' FROM mealie_queue
            """.trimIndent(),
        )
    }
}

internal fun SyncProgress.withPortionWork(workInfo: WorkInfo?, sdkInt: Int = Build.VERSION.SDK_INT, online: Boolean = true): SyncProgress {
    val reason = if (sdkInt >= 31 && workInfo?.state != WorkInfo.State.RUNNING) workInfo?.stopReason?.toSyncStopReason() else null
    val visiblePause = when {
        pause != null && pause != SyncPause.Android || workInfo?.state == WorkInfo.State.RUNNING -> pause
        reason == SyncStopReason.LostNetwork -> SyncPause.Network
        reason != null || workInfo?.state == WorkInfo.State.CANCELLED -> SyncPause.Android
        workInfo?.state == WorkInfo.State.ENQUEUED && workInfo.runAttemptCount > 0 -> SyncPause.Android
        pause == null && workInfo?.state == WorkInfo.State.ENQUEUED && !online -> SyncPause.WaitingForNetwork
        else -> pause
    }
    return copy(pause = visiblePause, stopReason = reason.takeIf { visiblePause == SyncPause.Android || visiblePause == SyncPause.Network })
}

private fun Int.toSyncStopReason(): SyncStopReason? = when (this) {
    WorkInfo.STOP_REASON_NOT_STOPPED -> null
    WorkInfo.STOP_REASON_CANCELLED_BY_APP -> SyncStopReason.AppCancelled
    WorkInfo.STOP_REASON_PREEMPT -> SyncStopReason.Preempted
    WorkInfo.STOP_REASON_TIMEOUT -> SyncStopReason.TimeLimit
    WorkInfo.STOP_REASON_DEVICE_STATE -> SyncStopReason.DeviceState
    WorkInfo.STOP_REASON_CONSTRAINT_BATTERY_NOT_LOW -> SyncStopReason.LowBattery
    WorkInfo.STOP_REASON_CONSTRAINT_CHARGING -> SyncStopReason.NeedsCharging
    WorkInfo.STOP_REASON_CONSTRAINT_CONNECTIVITY -> SyncStopReason.LostNetwork
    WorkInfo.STOP_REASON_CONSTRAINT_DEVICE_IDLE -> SyncStopReason.NeedsIdle
    WorkInfo.STOP_REASON_CONSTRAINT_STORAGE_NOT_LOW -> SyncStopReason.LowStorage
    WorkInfo.STOP_REASON_QUOTA -> SyncStopReason.Quota
    WorkInfo.STOP_REASON_BACKGROUND_RESTRICTION -> SyncStopReason.BackgroundRestricted
    WorkInfo.STOP_REASON_APP_STANDBY -> SyncStopReason.AppStandby
    WorkInfo.STOP_REASON_USER -> SyncStopReason.UserStopped
    WorkInfo.STOP_REASON_SYSTEM_PROCESSING -> SyncStopReason.SystemProcessing
    WorkInfo.STOP_REASON_ESTIMATED_APP_LAUNCH_TIME_CHANGED -> SyncStopReason.LaunchTimeChanged
    WorkInfo.STOP_REASON_FOREGROUND_SERVICE_TIMEOUT -> SyncStopReason.ForegroundServiceTimeout
    else -> SyncStopReason.Unknown
}

class MealieSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        container.ready()
        val outcome = try {
            container.mealieSync.runScheduled(
                inputData.getString(MealieSync.CONNECTION),
                inputData.getString(MealieSync.PASS),
                inputData.getInt(MealieSync.PORTION, 0),
                inputData.getBoolean(MealieSync.FULL, false),
                inputData.getBoolean(MealieSync.LOCAL, false),
                stopReason = {
                    if (Build.VERSION.SDK_INT >= 31) this.stopReason.takeUnless { it == WorkInfo.STOP_REASON_NOT_STOPPED } else null
                },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.w("AromaMealieSync", "WorkManager request failed: ${error.javaClass.simpleName}")
            return Result.retry()
        }
        return when (outcome) {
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
