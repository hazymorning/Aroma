package app.aroma.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Recipe
import app.aroma.data.settings.StoredValue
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.time.Clock

@Serializable
data class CookingTimer(
    val id: Long,
    val recipeId: String,
    val recipeName: String,
    /** The step it was started on, counted from 0. */
    val step: Int,
    /** The time that was asked for, to which minutes may have been added since. */
    val seconds: Int,
    val label: String,
    val durationMillis: Long,
    val endsAt: Long?,
    val remainingMillis: Long,
) {
    val isRunning: Boolean get() = endsAt != null

    fun remaining(now: Long): Long = endsAt?.let { (it - now).coerceAtLeast(0) } ?: remainingMillis

    internal fun toggled(now: Long): CookingTimer =
        if (isRunning) copy(endsAt = null, remainingMillis = remaining(now)) else copy(endsAt = now + remainingMillis)

    internal fun rung(): CookingTimer = copy(endsAt = null, remainingMillis = 0)

    internal fun shifted(millis: Long): CookingTimer = copy(endsAt = endsAt?.plus(millis))

    /** A minute more. One that has rung starts again. */
    internal fun longer(now: Long): CookingTimer =
        if (remaining(now) == 0L) {
            copy(durationMillis = MINUTE, endsAt = now + MINUTE, remainingMillis = MINUTE)
        } else {
            copy(durationMillis = durationMillis + MINUTE, endsAt = endsAt?.plus(MINUTE), remainingMillis = remainingMillis + MINUTE)
        }
}

private const val MINUTE = 60_000L

/** Timers run on when the cook leaves the recipe or Aroma is closed, and ring with the app in the background too. */
class CookingTimers(
    private val context: Context,
    dataStore: DataStore<Preferences>,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val stored = StoredValue(dataStore, "cooking_timers", ListSerializer(CookingTimer.serializer()))

    private val mutableTimers = MutableStateFlow<List<CookingTimer>>(emptyList())
    val timers: StateFlow<List<CookingTimer>> = mutableTimers.asStateFlow()

    private val mutableNow = MutableStateFlow(SystemClock.elapsedRealtime())
    val now: StateFlow<Long> = mutableNow.asStateFlow()

    private val mutableExactAlarms = MutableStateFlow(canUseExactAlarms())

    /** Without exact alarms a timer may ring late while the screen is off. */
    val exactAlarms: StateFlow<Boolean> = mutableExactAlarms.asStateFlow()

    private val mutableCanRing = MutableStateFlow(TimerNotifications.canRing(context))
    val canRing: StateFlow<Boolean> = mutableCanRing.asStateFlow()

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

    /** Goes on with the timers from before Aroma was closed. One that does not run is only of use to the [dish] being cooked. */
    suspend fun load(dish: String?) {
        val now = SystemClock.elapsedRealtime()
        val left =
            stored
                .read()
                .orEmpty()
                .map { it.shifted(-phoneStart()) }
                .map { if (it.remaining(now) == 0L) it.rung() else it }
                .filter { it.isRunning || it.recipeId == dish }
        mutableTimers.update { left + it }
        left.forEach(::schedule)
        scope.launch { timers.collect { list -> stored.write(list.map { it.shifted(phoneStart()) }.ifEmpty { null }) } }
    }

    /** Timers go by the phone's uptime, which begins anew when the phone restarts, so they are stored by the time of day. */
    private fun phoneStart(): Long = clock.millis() - SystemClock.elapsedRealtime()

    fun start(recipe: Recipe, step: Int, seconds: Int, label: String) {
        val length = seconds * 1000L
        val endsAt = SystemClock.elapsedRealtime() + length
        val timer =
            CookingTimer(System.nanoTime(), recipe.id, recipe.name, step, seconds, label, length, endsAt, remainingMillis = length)
        mutableTimers.update { it + timer }
        schedule(timer)
    }

    fun toggle(id: Long) {
        val toggled = change(id, CookingTimer::toggled) ?: return
        if (toggled.isRunning) schedule(toggled) else unschedule(toggled)
    }

    /** Unlike [toggle], a second tap on the button of a notification changes nothing. */
    fun pause(id: Long) {
        change(id) { now -> if (isRunning) toggled(now) else this }?.let(::unschedule)
    }

    fun addMinute(id: Long) {
        TimerNotifications.dismiss(context, id)
        change(id, CookingTimer::longer)?.let(::schedule)
    }

    /** What was stopped, so that it can go on after all. */
    fun dismiss(id: Long): CookingTimer? {
        val timer = mutableTimers.value.firstOrNull { it.id == id }
        timer?.let(::unschedule)
        TimerNotifications.dismiss(context, id)
        mutableTimers.update { list -> list.filterNot { it.id == id } }
        return timer
    }

    fun restore(timer: CookingTimer) {
        mutableTimers.update { list -> (list + timer).sortedBy { it.id } }
        schedule(timer)
    }

    private fun change(id: Long, how: CookingTimer.(now: Long) -> CookingTimer): CookingTimer? {
        val now = SystemClock.elapsedRealtime()
        return mutableTimers.updateAndGet { list -> list.map { if (it.id == id) it.how(now) else it } }.firstOrNull { it.id == id }
    }

    fun dismissAll(which: (CookingTimer) -> Boolean = { true }): List<CookingTimer> =
        mutableTimers.value.filter(which).onEach { dismiss(it.id) }

    /** In milliseconds. 0 if no timer runs for the recipe. */
    fun lastRingsIn(recipeId: String): Long {
        val now = SystemClock.elapsedRealtime()
        return mutableTimers.value.filter { it.recipeId == recipeId && it.isRunning }.maxOfOrNull { it.remaining(now) } ?: 0
    }

    /** What the cook has allowed meanwhile counts for the timers already running: to ring on time and to show how long they take. */
    fun followPermissions() {
        mutableExactAlarms.value = canUseExactAlarms()
        mutableCanRing.value = TimerNotifications.canRing(context)
        mutableTimers.value.forEach(::schedule)
    }

    private fun canUseExactAlarms() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        mutableNow.value = now
        val finished = mutableTimers.value.filter { it.isRunning && it.remaining(now) == 0L }
        mutableTimers.update { list -> list.map { if (it in finished) it.rung() else it } }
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
        val left = timer.remaining(SystemClock.elapsedRealtime())
        if (left > 0) TimerNotifications.showRunning(context, timer, left)
    }

    private fun unschedule(timer: CookingTimer) {
        alarms.cancel(alarm(timer))
        TimerNotifications.hideRunning(context, timer.id)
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
