package app.aroma.data.backup

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.createChannel
import app.aroma.data.settings.inAppLanguage
import app.aroma.post

object BackupNotifications {
    private const val CHANNEL = "backups"
    private const val FAILED = 1

    fun createChannel(context: Context) =
        context.createChannel(CHANNEL, R.string.backup_channel, R.string.backup_channel_description, NotificationManager.IMPORTANCE_DEFAULT)

    fun failed(context: Context) {
        val localized = context.inAppLanguage()
        val open =
            PendingIntent.getActivity(
                context,
                FAILED,
                LaunchRequest.Backup.intent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_recipes)
                .setContentTitle(localized.getString(R.string.backup_failed_title))
                .setContentText(localized.getString(R.string.backup_failed_message))
                .setStyle(NotificationCompat.BigTextStyle().bigText(localized.getString(R.string.backup_failed_message)))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
        context.post(CHANNEL, FAILED, notification)
    }

    fun succeeded(context: Context) = NotificationManagerCompat.from(context).cancel(CHANNEL, FAILED)
}
