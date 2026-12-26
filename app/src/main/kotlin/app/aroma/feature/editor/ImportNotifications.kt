package app.aroma.feature.editor

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import app.aroma.R
import app.aroma.createChannel
import app.aroma.post
import java.util.UUID

class Notice(
    @param:StringRes val title: Int,
    val text: String?,
    val page: Intent,
)

object ImportNotifications {
    private const val CHANNEL = "imports"
    private const val ENDED = 1

    fun createChannel(context: Context) =
        context.createChannel(CHANNEL, R.string.import_channel, R.string.import_channel_description, NotificationManager.IMPORTANCE_DEFAULT)

    fun foreground(context: Context, job: QueuedJob<*, *>, notice: Notice): ForegroundInfo {
        val running = running(context, job, notice).build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(job.id.hashCode(), running, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(job.id.hashCode(), running)
        }
    }

    fun post(context: Context, job: QueuedJob<*, *>, notice: Notice) {
        if (job.outcome == null) {
            context.post(null, job.id.hashCode(), running(context, job, notice).build())
        } else {
            context.post(job.id.toString(), ENDED, ended(context, job, notice).build())
        }
    }

    fun clear(context: Context, id: UUID) {
        val notifications = NotificationManagerCompat.from(context)
        notifications.cancel(id.hashCode())
        notifications.cancel(id.toString(), ENDED)
    }

    private fun running(context: Context, job: QueuedJob<*, *>, notice: Notice): NotificationCompat.Builder =
        notification(context, job, notice)
            .setProgress(0, 0, true)
            .setWhen(job.startedAt)
            .setUsesChronometer(true)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

    private fun ended(context: Context, job: QueuedJob<*, *>, notice: Notice): NotificationCompat.Builder =
        notification(context, job, notice)
            .setAutoCancel(true)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))

    private fun notification(context: Context, job: QueuedJob<*, *>, notice: Notice): NotificationCompat.Builder {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_recipes)
            .setContentTitle(context.getString(notice.title))
            .setContentText(notice.text)
            .setContentIntent(PendingIntent.getActivity(context, job.id.hashCode(), notice.page, flags))
    }
}
