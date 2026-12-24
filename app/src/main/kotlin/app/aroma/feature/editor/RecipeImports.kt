package app.aroma.feature.editor

import android.content.Context
import android.net.Uri
import androidx.work.Data
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.aroma.AppContainer
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.onError
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.toAromaError
import app.aroma.data.toFileError
import app.aroma.ui.components.doing
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.titleRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

typealias ImportJob = QueuedJob<ImportRequest, ImportOutcome>

sealed interface ImportOutcome {
    data class Added(val recipeId: String, val name: String) : ImportOutcome

    data class Failed(val error: AromaError) : ImportOutcome
}

/** The recipe gets the import's id, so an import that starts anew after Android closed Aroma never adds it twice. */
class RecipeImports(
    context: Context,
    private val scope: CoroutineScope,
    private val recipes: RecipeRepository,
    private val importer: RecipeImporter,
) : QueuedJobs<ImportRequest, ImportOutcome>(context, ImportWorker::class.java) {
    private val files = Dispatchers.IO.limitedParallelism(1)
    private val decoding = Dispatchers.IO.limitedParallelism(1)
    private val prepared get() = File(context.cacheDir, FOLDER)
    private val kept get() = File(context.noBackupFilesDir, FOLDER)

    override fun key(job: ImportJob): String = job.id.toString()

    fun start(request: ImportRequest): String {
        val job = ImportJob(UUID.randomUUID(), request, System.currentTimeMillis())
        show(job)
        scope.launch(files) {
            attempt {
                val photos = keep(request, File(kept, key(job)))
                enqueue(
                    job,
                    USE_AI to request.useAi,
                    TRANSLATE_TO to request.translateTo,
                    PHOTOS to photos.toTypedArray(),
                    SERVER_MAY_READ to request.serverMayRead,
                )
            }.onError { end(job, ImportOutcome.Failed(it)) }
        }
        return key(job)
    }

    private fun keep(request: ImportRequest, folder: File): List<String> =
        try {
            folder.mkdirs()
            File(folder, SOURCE).writeText(request.url + "\n" + request.text)
            request.photos.mapIndexed { index, photo -> photo.copyTo(File(folder, "photo-${index + 1}.jpg")).path }
        } catch (error: IOException) {
            folder.deleteRecursively()
            throw error.toFileError()
        }

    override fun queued(id: UUID, data: Data): ImportJob {
        val request =
            ImportRequest(
                url = "",
                useAi = data.getBoolean(USE_AI, false),
                translateTo = data.getString(TRANSLATE_TO),
                photos = data.getNullableStringArray(PHOTOS).orEmpty().mapNotNull { it?.let(::File) },
                serverMayRead = data.getBoolean(SERVER_MAY_READ, true),
            )
        return ImportJob(id, request, data.startedAt)
    }

    override suspend fun run(id: UUID, data: Data) {
        val job = queued(id, data)
        val folder = File(kept, key(job))
        val source = attempt { withContext(files) { source(data, folder) } ?: return }
        val request = source.map { job.request.copy(url = it.substringBefore('\n'), text = it.substringAfter('\n')) }
        val ended =
            runUnlessStopped(job.copy(request = request.getOrDefault(job.request))) { onStep ->
                attempt { importer.import(key(job), request.getOrThrow(), onStep) }
                    .fold({ ImportOutcome.Added(it.id, it.name) }) { ImportOutcome.Failed(it.toAromaError()) }
            }
        if (!ended) recipes.delete(key(job))
        withContext(files) { folder.deleteRecursively() }
    }

    /** An import that Aroma 1.6 began before the update brings its link and text along. */
    private fun source(data: Data, folder: File): String? =
        try {
            data.getString("url")?.let { it + "\n" + data.getString("text").orEmpty() }
                ?: File(folder, SOURCE).takeIf(File::exists)?.readText()
        } catch (error: IOException) {
            throw error.toFileError()
        }

    /** An import that ended before Android closed Aroma has added its recipe if that is there. */
    suspend fun recall(id: String) {
        if (job(id).value != null) return
        val recipe = recipes.get(id) ?: return
        show(ImportJob(UUID.fromString(id), ImportRequest(""), 0, outcome = ImportOutcome.Added(id, recipe.name)))
    }

    fun shown(id: String) = ImportNotifications.clear(context, UUID.fromString(id))

    /** Nothing of the import stays, as if it had never begun. */
    fun cancel(id: String) {
        forget(id)
        scope.launch(files) {
            File(kept, id).deleteRecursively()
            attempt { recipes.delete(id) }
        }
    }

    suspend fun cancelAll() {
        WorkManager.getInstance(context).cancelUniqueWork(QUEUE)
        forgetAll()
        withContext(files) { listOf(prepared, kept).forEach(File::deleteRecursively) }
    }

    suspend fun preparePhoto(uri: Uri): File {
        val photo = File(prepared, "${UUID.randomUUID()}.jpg")
        try {
            withContext(decoding) { savePickedPhoto(context, uri, photo) }
        } catch (error: Throwable) {
            discard(listOf(photo))
            throw error
        }
        return photo
    }

    fun discard(photos: List<File>) {
        scope.launch(files) { photos.forEach(File::delete) }
    }

    override fun notice(job: ImportJob, words: Context): Notice {
        val import = LaunchRequest.ShowImport(job.id).intent(words)
        return when (val outcome = job.outcome) {
            null -> Notice(R.string.import_running, job.steps.doing(words.resources), import)
            is ImportOutcome.Added -> Notice(R.string.import_added, outcome.name, LaunchRequest.Recipe(outcome.recipeId).intent(words))
            is ImportOutcome.Failed -> Notice(outcome.error.titleRes(), outcome.error.reason(words), import)
        }
    }

    private fun AromaError.reason(words: Context): String = (this as? AromaError.ImportFailed)?.detail ?: words.getString(messageRes())

    private companion object {
        const val FOLDER = "import-photos"
        const val SOURCE = "source.txt"
        const val USE_AI = "useAi"
        const val TRANSLATE_TO = "translateTo"
        const val PHOTOS = "photos"
        const val SERVER_MAY_READ = "serverMayRead"
    }
}

class ImportWorker(context: Context, params: WorkerParameters) : QueuedWorker(context, params, AppContainer::imports)
