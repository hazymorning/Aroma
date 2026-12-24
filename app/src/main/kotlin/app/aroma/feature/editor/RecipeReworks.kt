package app.aroma.feature.editor

import android.content.Context
import androidx.work.Data
import androidx.work.WorkerParameters
import app.aroma.AppContainer
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.importer.RecipeReworker
import app.aroma.data.importer.Rework
import app.aroma.data.toAromaError
import app.aroma.ui.components.doing
import app.aroma.ui.components.messageRes
import java.util.UUID

/** The [name] that the recipe has when the rework begins. */
data class ReworkRequest(val recipeId: String, val name: String, val translateTo: String?)

typealias ReworkJob = QueuedJob<ReworkRequest, ReworkOutcome>

sealed interface ReworkOutcome {
    data class Reworked(val rework: Rework) : ReworkOutcome

    data class Failed(val error: AromaError) : ReworkOutcome
}

class RecipeReworks(context: Context, private val reworker: RecipeReworker) :
    QueuedJobs<ReworkRequest, ReworkOutcome>(context, ReworkWorker::class.java) {
    override fun key(job: ReworkJob): String = job.request.recipeId

    fun start(request: ReworkRequest) {
        val job = ReworkJob(UUID.randomUUID(), request, System.currentTimeMillis())
        show(job)
        enqueue(job, RECIPE_ID to request.recipeId, NAME to request.name.take(MAX_NAME), TRANSLATE_TO to request.translateTo)
    }

    /** Once the page has shown how the rework ended. */
    fun shown(recipeId: String) = forget(recipeId)

    suspend fun undo(rework: Rework) = reworker.undo(rework)

    override fun queued(id: UUID, data: Data): ReworkJob {
        val request = ReworkRequest(data.getString(RECIPE_ID).orEmpty(), data.getString(NAME).orEmpty(), data.getString(TRANSLATE_TO))
        return ReworkJob(id, request, data.startedAt)
    }

    override suspend fun run(id: UUID, data: Data) {
        val job = queued(id, data)
        runUnlessStopped(job) { onStep ->
            attempt { reworker.rework(job.request.recipeId, job.request.translateTo, onStep) }
                .fold(ReworkOutcome::Reworked) { ReworkOutcome.Failed(it.toAromaError()) }
        }
    }

    override fun notice(job: ReworkJob, words: Context): Notice {
        val recipe = LaunchRequest.Recipe(job.request.recipeId).intent(words)
        return when (val outcome = job.outcome) {
            null -> Notice(R.string.recipe_rework_running, job.steps.doing(words.resources), recipe)
            is ReworkOutcome.Reworked -> Notice(R.string.recipe_reworked, job.request.name, recipe)
            is ReworkOutcome.Failed -> Notice(R.string.recipe_rework_failed, words.getString(outcome.error.messageRes()), recipe)
        }
    }

    private companion object {
        const val RECIPE_ID = "recipeId"
        const val NAME = "name"
        const val TRANSLATE_TO = "translateTo"
        const val MAX_NAME = 200
    }
}

class ReworkWorker(context: Context, params: WorkerParameters) : QueuedWorker(context, params, AppContainer::reworks)
