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
import app.aroma.appContainer
import app.aroma.createChannel
import app.aroma.data.settings.inAppLanguage
import app.aroma.notification
import app.aroma.post
import kotlinx.coroutines.launch

object TimerNotifications {
    private const val CHANNEL = "timers"

    /** Also the tag of its notifications, so that a timer's two don't get in each other's way. */
    private const val RUNNING = "running_timers"

    fun createChannels(context: Context) {
        context.createChannel(CHANNEL, R.string.timer_channel, R.string.timer_channel_description, NotificationManager.IMPORTANCE_HIGH) {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
            enableVibration(true)
        }
        context.createChannel(
            RUNNING,
            R.string.timer_running_channel,
            R.string.timer_running_channel_description,
            NotificationManager.IMPORTANCE_LOW,
        ) { setShowBadge(false) }
    }

    /** The tone comes with the notification, so without it a timer ends in silence. */
    fun canRing(context: Context): Boolean =
        with(NotificationManagerCompat.from(context)) {
            areNotificationsEnabled() && getNotificationChannelCompat(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

    /** Counts down without a sound. Android takes it away at the end, also when Aroma is not running any more. */
    fun showRunning(context: Context, timer: CookingTimer, remaining: Long) {
        val localized = context.inAppLanguage()
        val notification =
            context
                .notification(RUNNING, R.drawable.ic_timer)
                .setContentTitle(timer.label)
                .setContentText(timer.recipeName)
                .setWhen(System.currentTimeMillis() + remaining)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setTimeoutAfter(remaining)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setContentIntent(open(context))
                .addAction(0, localized.getString(R.string.timer_pause), TimerButtonReceiver.pause(context, timer.id))
                .addAction(0, localized.getString(R.string.cook_timer_minute), TimerButtonReceiver.minute(context, timer.id))
                .build()
        context.post(RUNNING, timer.id.hashCode(), notification)
    }

    fun hideRunning(context: Context, id: Long) = NotificationManagerCompat.from(context).cancel(RUNNING, id.hashCode())

    /** Also stops the alarm tone. */
    fun dismiss(context: Context, id: Long) = NotificationManagerCompat.from(context).cancel(id.hashCode())

    fun showFinished(context: Context, id: Long, title: String) {
        hideRunning(context, id)
        val notification =
            context
                .notification(CHANNEL, R.drawable.ic_timer)
                .setContentTitle(context.inAppLanguage().getString(R.string.timer_finished_title))
                .setContentText(title)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open(context))
                .build()
        context.post(null, id.hashCode(), notification)
    }

    private fun open(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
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

/** The buttons below a countdown. Aroma may have been closed since the timer was started. */
class TimerButtonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = context.appContainer
        val id = intent.getLongExtra(EXTRA_ID, 0)
        val pending = goAsync()
        container.scope.launch {
            container.ready()
            when (intent.action) {
                PAUSE -> container.timers.pause(id)
                MINUTE -> container.timers.addMinute(id)
            }
            pending.finish()
        }
    }

    companion object {
        private const val PAUSE = "app.aroma.action.PAUSE_TIMER"
        private const val MINUTE = "app.aroma.action.ADD_MINUTE"
        private const val EXTRA_ID = "id"

        fun pause(context: Context, id: Long): PendingIntent = button(context, PAUSE, id)

        fun minute(context: Context, id: Long): PendingIntent = button(context, MINUTE, id)

        private fun button(context: Context, action: String, id: Long): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                id.hashCode(),
                Intent(action, null, context, TimerButtonReceiver::class.java).putExtra(EXTRA_ID, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
    }
}
