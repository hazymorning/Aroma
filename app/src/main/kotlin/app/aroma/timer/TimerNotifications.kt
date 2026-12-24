package app.aroma.timer

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.aroma.MainActivity
import app.aroma.R
import app.aroma.createChannel
import app.aroma.data.settings.inAppLanguage
import app.aroma.post

object TimerNotifications {
    private const val CHANNEL = "timers"

    fun createChannel(context: Context) =
        context.createChannel(CHANNEL, R.string.timer_channel, R.string.timer_channel_description, NotificationManager.IMPORTANCE_HIGH) {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            enableVibration(true)
        }

    /** Also stops the alarm tone. */
    fun dismiss(context: Context, id: Long) = NotificationManagerCompat.from(context).cancel(id.hashCode())

    fun showFinished(context: Context, id: Long, title: String) {
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle(context.inAppLanguage().getString(R.string.timer_finished_title))
                .setContentText(title)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build()
        context.post(null, id.hashCode(), notification)
    }
}

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) =
        TimerNotifications.showFinished(context, intent.getLongExtra(EXTRA_ID, 0), intent.getStringExtra(EXTRA_TITLE).orEmpty())

    companion object {
        const val EXTRA_ID = "id"

        /** Named as in 1.6.0, whose timers may still run when Aroma is updated. */
        const val EXTRA_TITLE = "recipe"
    }
}
