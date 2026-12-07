package app.aroma.feature.editor

import android.content.Context
import android.net.Uri
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.aroma.AppContainer
import app.aroma.appContainer
import app.aroma.data.AromaError
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.toAromaError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Import state shared by its screen and notification; [startedAt] is wall-clock millis. */
data class ImportJob(
    val request: ImportRequest,
    val startedAt: Long,
    val steps: List<ImportStep> = emptyList(),
    val outcome: ImportOutcome? = null,
) {
    /** Appends [step] unless it repeats the last step. */
    fun next(step: ImportStep): ImportJob = if (steps.lastOrNull() == step) this else copy(steps = steps + step)
}

sealed interface ImportOutcome {
    data class Added(val recipeId: String, val name: String) : ImportOutcome

    data class Failed(val error: AromaError) : ImportOutcome
}

/** Runs imports one at a time in the background so they outlive the screen; the recipe takes the import's id. */
class RecipeImports(private val context: Context, private val importer: RecipeImporter) {
    private val jobs = ConcurrentHashMap<UUID, MutableStateFlow<ImportJob?>>()

    /**
     * Running imports, and imports cancelled before they started.
     * Both change only under [lock] with the job state, so an import cancelled while starting never reappears.
     */
    private val running = HashMap<UUID, Job>()
    private val stopped = HashSet<UUID>()
    private val lock = Any()

    /** Prepares one photo at a time so large bitmaps never pile up in memory. */
    private val preparing = Mutex()

    private fun state(id: UUID) = jobs.getOrPut(id) { MutableStateFlow(null) }

    /** Live state of import [id]; null after cancellation or a process restart. */
    fun job(id: UUID): StateFlow<ImportJob?> = state(id)

    /** Queues an import and copies its photos out of the cache, which Android may clear before it runs. */
    suspend fun start(request: ImportRequest): UUID {
        val id = UUID.randomUUID()
        val startedAt = System.currentTimeMillis()
        val queued = if (request.photos.isEmpty()) request else request.copy(photos = keep(request.photos, photosOf(id)))
        val work =
            OneTimeWorkRequestBuilder<ImportWorker>()
                .setId(id)
                .setInputData(ImportWorker.input(queued, startedAt))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        state(id).value = ImportJob(queued, startedAt)
        WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        return id
    }

    /** Downscales a photo into the cache until the import starts; null when unreadable. */
    suspend fun preparePhoto(uri: Uri): File? =
        preparing.withLock {
            val photo = File(context.cacheDir, "$PHOTO_FOLDER/${UUID.randomUUID()}.jpg")
            val prepared = savePickedPhoto(context, uri, photo)
            // A fresh camera photo was cached only for this copy, so drop it now.
            withContext(Dispatchers.IO) { forgetCameraPhoto(context, uri) }
            photo.takeIf { prepared }
        }

    /** Deletes unused prepared photos off the main thread; started imports keep their own copies. */
    fun discard(photos: List<File>) {
        if (photos.isNotEmpty()) Dispatchers.IO.asExecutor().execute { photos.forEach(File::delete) }
    }

    /** Clears the outcome notification once the screen has shown how import [id] ended. */
    fun shown(id: UUID) = ImportNotifications.dismiss(context, id)

    /**
     * Stops import [id], running or queued, as if it never started.
     * Cancelling its work instead would also cancel the imports queued behind it.
     */
    fun cancel(id: UUID) {
        synchronized(lock) {
            val import = running[id]
            if (import != null) import.cancel() else stopped += id
            state(id).value = null
        }
        ImportNotifications.dismiss(context, id)
    }

    /** Cancels all queued imports and deletes their photos, as when all data is deleted. */
    fun cancelAll() {
        WorkManager.getInstance(context).cancelUniqueWork(QUEUE)
        jobs.values.forEach { it.value = null }
        File(context.cacheDir, PHOTO_FOLDER).deleteRecursively()
        File(context.noBackupFilesDir, PHOTO_FOLDER).deleteRecursively()
    }

    /**
     * Runs import [id] for its worker; text too long for [saved] comes from the in-memory request.
     * A rerun after process death finds the recipe an earlier run saved, since it takes the import's id.
     */
    internal suspend fun run(id: UUID, saved: ImportRequest, startedAt: Long) {
        val state = state(id)
        val request = state.value?.request ?: saved
        // Screens collect only while visible, so no subscriber means nobody sees the import.
        val seen = { state.subscriptionCount.value > 0 }
        val onStep = { step: ImportStep ->
            val job = state.updateAndGet { it?.next(step) }
            if (job != null && !seen()) ImportNotifications.running(context, id, job)
        }
        val outcome =
            try {
                supervisorScope {
                    val import = async(start = CoroutineStart.LAZY) { importer.import(id.toString(), request, onStep) }
                    val started =
                        synchronized(lock) {
                            if (stopped.remove(id)) return@synchronized false
                            state.value = ImportJob(request, startedAt)
                            running[id] = import
                            true
                        }
                    if (!started) {
                        // A lazy child that never started would still keep the scope waiting.
                        import.cancel()
                        return@supervisorScope null
                    }
                    try {
                        val recipe = import.await()
                        ImportOutcome.Added(recipe.id, recipe.name)
                    } catch (error: Exception) {
                        when {
                            // Cancelled by the user while the worker runs on: end quietly so the queue moves on.
                            error is CancellationException && import.isCancelled && isActive -> null

                            else -> ImportOutcome.Failed(error.toAromaError())
                        }
                    } finally {
                        synchronized(lock) { running.remove(id) }
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { photosOf(id).deleteRecursively() }
            } ?: return
        val job = state.updateAndGet { it?.copy(outcome = outcome) } ?: return
        ImportNotifications.ended(context, id, job, seen())
    }

    private fun photosOf(id: UUID) = File(context.noBackupFilesDir, "$PHOTO_FOLDER/$id")

    /** Copies the photos into [folder]; non-cancellable so closing the screen mid-copy loses nothing. */
    private suspend fun keep(photos: List<File>, folder: File): List<File> =
        withContext(NonCancellable + Dispatchers.IO) {
            photos.mapIndexedNotNull { index, photo ->
                try {
                    photo.copyTo(File(folder, "photo-${index + 1}.jpg"), overwrite = true)
                } catch (_: IOException) {
                    // Cache cleared or disk full: continue with the remaining photos.
                    null
                }
            }
        }

    internal companion object {
        /** One queue for imports and reworks, so they run one at a time. */
        const val QUEUE = "recipe-import"
        private const val PHOTO_FOLDER = "import-photos"
    }
}

/** Runs one import or rework, as a foreground service where Android allows it. */
abstract class QueuedWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    /** Wall-clock millis when the job was queued. */
    protected val startedAt: Long get() = inputData.getLong(STARTED_AT, System.currentTimeMillis())

    protected abstract suspend fun run(container: AppContainer)

    /** Always succeeds so a failed job does not cancel the jobs queued behind it. */
    override suspend fun doWork(): Result {
        val container = applicationContext.appContainer
        try {
            setForeground(getForegroundInfo())
        } catch (_: IllegalStateException) {
            // Android forbids starting a foreground service from the background; run without one.
        }
        container.ready()
        run(container)
        return Result.success()
    }

    protected companion object {
        const val STARTED_AT = "startedAt"
    }
}

/** Runs one import. */
class ImportWorker(context: Context, params: WorkerParameters) : QueuedWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo = ImportNotifications.foreground(applicationContext, id, startedAt)

    override suspend fun run(container: AppContainer) = container.imports.run(id, request(inputData), startedAt)

    companion object {
        private const val URL = "url"
        private const val TEXT = "text"
        private const val USE_AI = "useAi"
        private const val TRANSLATE_TO = "translateTo"
        private const val PHOTOS = "photos"
        private const val SERVER_MAY_READ = "serverMayRead"

        /** Fits a long caption; at 3 bytes per char it stays within WorkManager's input data limit. */
        private const val MAX_SAVED_TEXT = 2400

        fun input(request: ImportRequest, startedAt: Long): Data =
            workDataOf(
                URL to request.url,
                TEXT to request.text.takeIf { it.length <= MAX_SAVED_TEXT },
                USE_AI to request.useAi,
                TRANSLATE_TO to request.translateTo,
                PHOTOS to request.photos.map { it.path }.toTypedArray(),
                SERVER_MAY_READ to request.serverMayRead,
                STARTED_AT to startedAt,
            )

        /** Inverse of [input]; text too long to persist comes back empty. */
        internal fun request(data: Data): ImportRequest =
            ImportRequest(
                url = data.getString(URL).orEmpty(),
                text = data.getString(TEXT).orEmpty(),
                useAi = data.getBoolean(USE_AI, false),
                translateTo = data.getString(TRANSLATE_TO),
                photos = data.getStringArray(PHOTOS).orEmpty().map(::File),
                serverMayRead = data.getBoolean(SERVER_MAY_READ, true),
            )
    }
}
