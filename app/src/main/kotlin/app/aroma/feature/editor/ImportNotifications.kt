package app.aroma.feature.editor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import app.aroma.R
import app.aroma.checkNotificationPermission
import app.aroma.data.AromaError
import app.aroma.data.importer.ImportStep
import app.aroma.data.settings.inAppLanguage
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.titleRes
import app.aroma.ui.navigation.LaunchRequest
import java.util.UUID

/**
 * The running notification keeps an import or rework in the foreground after the app is left.
 * The outcome is posted only when its screen was not open to show it.
 */
object ImportNotifications {
    private const val CHANNEL = "imports"

    /** Id of every outcome notification; the job id as tag tells them apart. */
    private const val ENDED = 1

    fun createChannel(context: Context) {
        val channel =
            NotificationChannel(CHANNEL, context.getString(R.string.import_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.import_channel_description)
            }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun foreground(context: Context, id: UUID, startedAt: Long): ForegroundInfo =
        foreground(id, importing(context.inAppLanguage(), id, startedAt, steps = emptyList()))

    /** The rework's notification opens its recipe when tapped. */
    fun foreground(context: Context, job: ReworkJob): ForegroundInfo = foreground(job.id, reworking(context.inAppLanguage(), job))

    /** Shows [job]'s current step in the ongoing notification. */
    fun running(context: Context, id: UUID, job: ImportJob) {
        notify(context, null, id.hashCode(), importing(context.inAppLanguage(), id, job.startedAt, job.steps))
    }

    /** Shows [job]'s current step in the ongoing notification. */
    fun running(context: Context, job: ReworkJob) {
        notify(context, null, job.id.hashCode(), reworking(context.inAppLanguage(), job))
    }

    /** Clears the running notification and posts the outcome unless the import's screen [seen] it. */
    fun ended(context: Context, id: UUID, job: ImportJob, seen: Boolean) =
        finish(context, id, seen) { localized ->
            when (val outcome = job.outcome) {
                is ImportOutcome.Added -> {
                    val recipe = LaunchRequest.Recipe(outcome.recipeId).intent(context)
                    ended(localized, id, localized.getString(R.string.import_added), outcome.name, recipe)
                }

                is ImportOutcome.Failed -> {
                    val reason = outcome.error.let { (it as? AromaError.ImportFailed)?.detail ?: localized.getString(it.messageRes()) }
                    ended(
                        localized,
                        id,
                        localized.getString(outcome.error.titleRes()),
                        reason,
                        LaunchRequest.ShowImport(id).intent(context),
                    )
                }

                null -> {
                    null
                }
            }
        }

    /** Like the import overload, but a failed rework opens the recipe too. */
    fun ended(context: Context, job: ReworkJob, seen: Boolean) =
        finish(context, job.id, seen) { localized ->
            val recipe = LaunchRequest.Recipe(job.request.recipeId).intent(context)
            when (val outcome = job.outcome) {
                is ReworkOutcome.Reworked -> {
                    ended(localized, job.id, localized.getString(R.string.recipe_reworked), job.request.name, recipe)
                }

                is ReworkOutcome.Failed -> {
                    ended(
                        localized,
                        job.id,
                        localized.getString(R.string.recipe_rework_failed),
                        localized.getString(outcome.error.messageRes()),
                        recipe,
                    )
                }

                null -> {
                    null
                }
            }
        }

    /** Clears [id]'s running notification and, unless its screen [seen] how it ended, posts the one [outcome] builds. */
    private fun finish(context: Context, id: UUID, seen: Boolean, outcome: (Context) -> Notification?) {
        NotificationManagerCompat.from(context).cancel(id.hashCode())
        if (seen) return
        outcome(context.inAppLanguage())?.let { notify(context, id.toString(), ENDED, it) }
    }

    /** Clears the outcome notification once a screen has shown the result. */
    fun dismiss(context: Context, id: UUID) {
        NotificationManagerCompat.from(context).cancel(id.toString(), ENDED)
    }

    private fun foreground(id: UUID, notification: Notification): ForegroundInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(id.hashCode(), notification)
        }

    private fun importing(context: Context, id: UUID, startedAt: Long, steps: List<ImportStep>): Notification =
        running(context, id, context.getString(R.string.import_running), startedAt, steps, LaunchRequest.ShowImport(id).intent(context))

    private fun reworking(context: Context, job: ReworkJob): Notification =
        running(
            context,
            job.id,
            context.getString(R.string.recipe_rework_running),
            job.startedAt,
            job.steps,
            LaunchRequest.Recipe(job.request.recipeId).intent(context),
        )

    private fun running(
        context: Context,
        id: UUID,
        title: String,
        startedAt: Long,
        steps: List<ImportStep>,
        intent: Intent,
    ): Notification =
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_recipes)
            .setContentTitle(title)
            .setContentText(steps.doing(context.resources))
            .setProgress(0, 0, true)
            .setWhen(startedAt)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(open(context, id, intent))
            .build()

    private fun ended(
        context: Context,
        id: UUID,
        title: String,
        text: String,
        intent: Intent,
    ): Notification =
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_recipes)
            .setAutoCancel(true)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(context, id, intent))
            .build()

    private fun open(context: Context, id: UUID, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, id.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun notify(context: Context, tag: String?, id: Int, notification: Notification) {
        if (!context.checkNotificationPermission()) return
        NotificationManagerCompat.from(context).notify(tag, id, notification)
    }
}
