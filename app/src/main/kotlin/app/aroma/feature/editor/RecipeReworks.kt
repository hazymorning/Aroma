package app.aroma.feature.editor

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.aroma.AromaApplication
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.importer.ImportStep
import app.aroma.data.importer.RecipeReworker
import app.aroma.data.toAromaError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** [name] is captured at start for the notifications; [translateTo] is null for no translation. */
data class ReworkRequest(val recipeId: String, val name: String, val translateTo: String?)

/** Rework state shared by the recipe page and notifications; [startedAt] is wall-clock millis. */
data class ReworkJob(
    val id: UUID,
    val request: ReworkRequest,
    val startedAt: Long,
    val steps: List<ImportStep> = emptyList(),
    val outcome: ReworkOutcome? = null,
) {
    /** Appends [step] unless it repeats the last step. */
    fun next(step: ImportStep): ReworkJob = if (steps.lastOrNull() == step) this else copy(steps = steps + step)
}

sealed interface ReworkOutcome {
    /** [before] allows undo; it is null when a rerun after process death no longer knows it. */
    data class Reworked(val before: Recipe?) : ReworkOutcome

    data class Failed(val error: AromaError) : ReworkOutcome
}

/** Runs reworks in the import queue so they outlive the page; pages find a rework by recipe id. */
class RecipeReworks(private val context: Context, private val reworker: RecipeReworker) {
    private val jobs = ConcurrentHashMap<String, MutableStateFlow<ReworkJob?>>()

    private fun state(recipeId: String) = jobs.getOrPut(recipeId) { MutableStateFlow(null) }

    /** Live rework of [recipeId], or null when there is none. */
    fun job(recipeId: String): StateFlow<ReworkJob?> = state(recipeId)

    /** Queues a rework behind any running import or rework. */
    fun start(request: ReworkRequest) {
        val startedAt = System.currentTimeMillis()
        val work =
            OneTimeWorkRequestBuilder<ReworkWorker>()
                .setInputData(ReworkWorker.input(request, startedAt))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        state(request.recipeId).value = ReworkJob(work.id, request, startedAt)
        WorkManager.getInstance(context).enqueueUniqueWork(RecipeImports.QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    /** Clears the rework and its notification once the page has shown the outcome. */
    fun shown(recipeId: String) {
        val state = state(recipeId)
        state.value?.let { ImportNotifications.dismiss(context, it.id) }
        state.value = null
    }

    suspend fun undo(before: Recipe) = reworker.undo(before)

    /** Clears rework state and notes when all data is deleted; [RecipeImports.cancelAll] cancels the work. */
    fun forgetAll() {
        jobs.values.forEach { it.value = null }
        File(context.noBackupFilesDir, NOTES_FOLDER).deleteRecursively()
    }

    /** Runs rework [id]; a [rerun] after process death skips the AI if a note on disk shows the recipe was saved. */
    internal suspend fun run(id: UUID, request: ReworkRequest, startedAt: Long, rerun: Boolean) {
        val state = state(request.recipeId)
        state.value = ReworkJob(id, request, startedAt)
        // The page collects only while visible, so no subscriber means nobody sees the rework.
        val seen = { state.subscriptionCount.value > 0 }
        val onStep = { step: ImportStep ->
            val job = state.updateAndGet { it?.next(step) }
            if (job != null && !seen()) ImportNotifications.running(context, job)
        }
        val done = File(context.noBackupFilesDir, "$NOTES_FOLDER/$id")
        val outcome =
            if (rerun && done.exists()) {
                ReworkOutcome.Reworked(before = null)
            } else {
                try {
                    val before = reworker.rework(request.recipeId, request.translateTo, onStep)
                    // Lets a rerun after process death know the recipe is already saved.
                    withContext(Dispatchers.IO) { done.note() }
                    ReworkOutcome.Reworked(before)
                } catch (error: Exception) {
                    // Catch everything so the rework always ends with an outcome instead of hanging.
                    ReworkOutcome.Failed(error.toAromaError())
                }
            }
        withContext(Dispatchers.IO) { done.delete() }
        val job = state.updateAndGet { it?.copy(outcome = outcome) } ?: return
        ImportNotifications.ended(context, job, seen())
    }

    private fun File.note() {
        parentFile?.mkdirs()
        createNewFile()
    }

    private companion object {
        const val NOTES_FOLDER = "reworks"
    }
}

/** Runs one rework, as a foreground service where Android allows it. */
class ReworkWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo(): ForegroundInfo =
        ImportNotifications.foreground(applicationContext, ReworkJob(id, request(inputData), inputData.startedAt))

    /** Always succeeds so a failed rework does not cancel the work queued behind it. */
    override suspend fun doWork(): Result {
        val container = (applicationContext as AromaApplication).container
        try {
            setForeground(getForegroundInfo())
        } catch (_: IllegalStateException) {
            // Android forbids starting a foreground service from the background; run without one.
        }
        container.ready()
        container.reworks.run(id, request(inputData), inputData.startedAt, rerun = runAttemptCount > 0)
        return Result.success()
    }

    private val Data.startedAt: Long get() = getLong(STARTED_AT, System.currentTimeMillis())

    companion object {
        private const val RECIPE_ID = "recipeId"
        private const val NAME = "name"
        private const val TRANSLATE_TO = "translateTo"
        private const val STARTED_AT = "startedAt"

        fun input(request: ReworkRequest, startedAt: Long): Data =
            workDataOf(
                RECIPE_ID to request.recipeId,
                NAME to request.name,
                TRANSLATE_TO to request.translateTo,
                STARTED_AT to startedAt,
            )

        private fun request(data: Data): ReworkRequest =
            ReworkRequest(
                recipeId = data.getString(RECIPE_ID).orEmpty(),
                name = data.getString(NAME).orEmpty(),
                translateTo = data.getString(TRANSLATE_TO),
            )
    }
}
