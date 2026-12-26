package app.aroma.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Recipe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

data class CookingTimer(
    val id: Long,
    val recipeId: String,
    val recipeName: String,
    val label: String,
    val durationMillis: Long,
    val endsAt: Long?,
    val remainingMillis: Long,
) {
    val isRunning: Boolean get() = endsAt != null

    fun remaining(now: Long): Long = endsAt?.let { (it - now).coerceAtLeast(0) } ?: remainingMillis

    internal fun toggled(now: Long): CookingTimer =
        if (isRunning) copy(endsAt = null, remainingMillis = remaining(now)) else copy(endsAt = now + remainingMillis)
}

/** Timers run on when the cook leaves the recipe, and ring with the app in the background too. */
class CookingTimers(private val context: Context, scope: CoroutineScope) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    private val mutableTimers = MutableStateFlow<List<CookingTimer>>(emptyList())
    val timers: StateFlow<List<CookingTimer>> = mutableTimers.asStateFlow()

    private val mutableNow = MutableStateFlow(SystemClock.elapsedRealtime())
    val now: StateFlow<Long> = mutableNow.asStateFlow()

    private val mutableExactAlarms = MutableStateFlow(canUseExactAlarms())

    /** Without exact alarms a timer may ring late while the screen is off. */
    val exactAlarms: StateFlow<Boolean> = mutableExactAlarms.asStateFlow()

    init {
        scope.launch {
            mutableTimers
                .map { list -> list.any { it.isRunning } }
                .distinctUntilChanged()
                .collectLatest { running ->
                    while (running) {
                        tick()
                        delay(1000 - SystemClock.elapsedRealtime() % 1000)
                    }
                }
        }
    }

    fun start(recipe: Recipe, seconds: Int, label: String) {
        val length = seconds * 1000L
        val endsAt = SystemClock.elapsedRealtime() + length
        val timer = CookingTimer(System.nanoTime(), recipe.id, recipe.name, label, length, endsAt, remainingMillis = length)
        mutableTimers.update { it + timer }
        schedule(timer)
    }

    fun toggle(id: Long) {
        val now = SystemClock.elapsedRealtime()
        val timers = mutableTimers.updateAndGet { list -> list.map { if (it.id == id) it.toggled(now) else it } }
        val toggled = timers.firstOrNull { it.id == id } ?: return
        if (toggled.isRunning) schedule(toggled) else alarms.cancel(alarm(toggled))
    }

    fun dismiss(id: Long) {
        mutableTimers.value.firstOrNull { it.id == id }?.let { alarms.cancel(alarm(it)) }
        TimerNotifications.dismiss(context, id)
        mutableTimers.update { list -> list.filterNot { it.id == id } }
    }

    fun dismissAll() = mutableTimers.value.forEach { dismiss(it.id) }

    /** Once the cook allows exact alarms, the timers already running ring on time as well. */
    fun useExactAlarms() {
        mutableExactAlarms.value = canUseExactAlarms()
        if (exactAlarms.value) mutableTimers.value.forEach(::schedule)
    }

    private fun canUseExactAlarms() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        mutableNow.value = now
        val finished = mutableTimers.value.filter { it.isRunning && it.remaining(now) == 0L }
        mutableTimers.update { list -> list.map { if (it in finished) it.toggled(now) else it } }
        finished.forEach { timer ->
            alarms.cancel(alarm(timer))
            TimerNotifications.showFinished(context, timer.id, timer.title)
        }
    }

    private fun schedule(timer: CookingTimer) {
        val endsAt = timer.endsAt ?: return
        if (exactAlarms.value) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAt, alarm(timer))
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, endsAt, alarm(timer))
        }
    }

    private fun alarm(timer: CookingTimer): PendingIntent {
        val rings =
            Intent(context, TimerAlarmReceiver::class.java)
                .putExtra(TimerAlarmReceiver.EXTRA_ID, timer.id)
                .putExtra(TimerAlarmReceiver.EXTRA_TITLE, timer.title)
        return PendingIntent.getBroadcast(
            context,
            timer.id.hashCode(),
            rings,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private val CookingTimer.title: String get() = listOf(recipeName, label).filter { it.isNotBlank() }.joinToString(SEPARATOR)
}
