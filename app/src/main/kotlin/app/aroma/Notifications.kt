package app.aroma

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

fun Context.checkNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

fun Context.notification(
    channel: String,
    @DrawableRes icon: Int = R.drawable.aroma_mark,
): NotificationCompat.Builder = NotificationCompat.Builder(this, channel).setSmallIcon(icon)

fun Context.post(tag: String?, id: Int, notification: Notification) {
    if (checkNotificationPermission()) NotificationManagerCompat.from(this).notify(tag, id, notification)
}

fun Context.createChannel(
    id: String,
    @StringRes name: Int,
    @StringRes description: Int,
    importance: Int,
    more: NotificationChannel.() -> Unit = {},
) {
    val channel = NotificationChannel(id, getString(name), importance)
    channel.description = getString(description)
    channel.more()
    getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
}
