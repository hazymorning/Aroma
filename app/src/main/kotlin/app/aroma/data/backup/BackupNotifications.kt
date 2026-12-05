package app.aroma.data.backup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.aroma.R
import app.aroma.checkNotificationPermission
import app.aroma.data.settings.inAppLanguage
import app.aroma.ui.navigation.LaunchRequest

/** The notification that tells of a backup into the folder that failed, which opens the backup's settings. */
object BackupNotifications {
    private const val CHANNEL = "backups"
    private const val FAILED = 1

    fun createChannel(context: Context) {
        val channel =
            NotificationChannel(CHANNEL, context.getString(R.string.backup_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.backup_channel_description)
            }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun failed(context: Context) {
        if (!context.checkNotificationPermission()) return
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
        NotificationManagerCompat.from(context).notify(CHANNEL, FAILED, notification)
    }

    /** Takes the notice of a failed backup away, once one worked again. */
    fun succeeded(context: Context) = NotificationManagerCompat.from(context).cancel(CHANNEL, FAILED)
}
