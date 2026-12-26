package app.aroma.feature.editor

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.aroma.AppContainer
import app.aroma.appContainer
import app.aroma.data.attempt
import app.aroma.data.settings.inAppLanguage
import app.aroma.data.sync.ImportStep
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class QueuedJob<R, O>(
    val id: UUID,
    val request: R,
    val startedAt: Long,
    val steps: List<ImportStep> = emptyList(),
    val outcome: O? = null,
)

/**
 * Imports and reworks run one after another, and go on when the cook leaves their page or Aroma. A notification then says
 * how far one is and how it ended. While its page is open, only the page says so.
 */
abstract class QueuedJobs<R, O>(protected val context: Context, private val worker: Class<out QueuedWorker>) {
    private val jobs = ConcurrentHashMap<String, MutableStateFlow<QueuedJob<R, O>?>>()
    private val stopped = MutableStateFlow(emptySet<UUID>())

    protected abstract fun key(job: QueuedJob<R, O>): String

    protected abstract fun queued(id: UUID, data: Data): QueuedJob<R, O>

    protected abstract fun notice(job: QueuedJob<R, O>, words: Context): Notice

    abstract suspend fun run(id: UUID, data: Data)

    fun foreground(id: UUID, data: Data): ForegroundInfo {
        val words = context.inAppLanguage()
        val job = queued(id, data)
        return ImportNotifications.foreground(words, job, notice(job, words))
    }

    fun job(key: String): StateFlow<QueuedJob<R, O>?> = state(key)

    fun forgetAll() = jobs.keys.forEach(::forget)

    protected fun show(job: QueuedJob<R, O>) {
        state(key(job)).value = job
    }

    protected fun forget(key: String) {
        val job = state(key).getAndUpdate { null } ?: return
        stopped.update { it + job.id }
        ImportNotifications.clear(context, job.id)
    }

    protected fun enqueue(job: QueuedJob<R, O>, vararg input: Pair<String, Any?>) {
        val work =
            OneTimeWorkRequest
                .Builder(worker)
                .setId(job.id)
                .setInputData(workDataOf(STARTED_AT to job.startedAt, *input))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    protected suspend fun runUnlessStopped(job: QueuedJob<R, O>, work: suspend (onStep: (ImportStep) -> Unit) -> O): Boolean {
        val outcome =
            stopped
                .map { job.id in it }
                .distinctUntilChanged()
                .mapLatest { isStopped ->
                    if (isStopped) return@mapLatest null
                    show(job)
                    work { step -> tell(job) { if (it.steps.lastOrNull() == step) it else it.copy(steps = it.steps + step) } }
                }.first()
        return end(job, outcome)
    }

    protected fun end(job: QueuedJob<R, O>, outcome: O?): Boolean {
        ImportNotifications.clear(context, job.id)
        return tell(job) { ended -> outcome?.let { ended.copy(outcome = it) } }
    }

    private fun tell(job: QueuedJob<R, O>, change: (QueuedJob<R, O>) -> QueuedJob<R, O>?): Boolean {
        val state = state(key(job))
        val now = state.updateAndGet { it?.let(change) } ?: return false
        if (state.subscriptionCount.value == 0) {
            val words = context.inAppLanguage()
            ImportNotifications.post(words, now, notice(now, words))
        }
        return true
    }

    private fun state(key: String) = jobs.getOrPut(key) { MutableStateFlow(null) }

    protected companion object {
        const val QUEUE = "recipe-import"
        private const val STARTED_AT = "startedAt"

        val Data.startedAt: Long get() = getLong(STARTED_AT, System.currentTimeMillis())
    }
}

abstract class QueuedWorker(context: Context, params: WorkerParameters, private val jobs: (AppContainer) -> QueuedJobs<*, *>) :
    CoroutineWorker(context, params) {
    private val container = context.appContainer

    override suspend fun getForegroundInfo(): ForegroundInfo = jobs(container).foreground(id, inputData)

    /** One that fails does not keep the ones waiting behind it from running. */
    override suspend fun doWork(): Result {
        attempt { setForeground(getForegroundInfo()) }
        container.ready()
        attempt { jobs(container).run(id, inputData) }
        return Result.success()
    }
}
