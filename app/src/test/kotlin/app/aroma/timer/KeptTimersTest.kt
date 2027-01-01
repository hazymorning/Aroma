package app.aroma.timer

import android.app.Application
import android.os.SystemClock
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.model.Recipe
import app.aroma.data.settings.StoredValue
import app.aroma.testing.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class KeptTimersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
    private val stored = StoredValue(store, "cooking_timers", ListSerializer(CookingTimer.serializer()))
    private val soup = Recipe(id = "soup", name = "Linsensuppe")

    @After
    fun close() = scope.cancel()

    @Test
    fun `timers run on while Aroma is closed and the phone is restarted`() {
        whileOpen { timers ->
            timers.start(soup, step = 0, seconds = 600, label = "Linsen")
            timers.start(soup, step = 1, seconds = 1200, label = "Reis")
            timers.start(soup, step = 2, seconds = 1200, label = "Brot")
            timers.pause(timers.all.last().id)
        }

        whileOpen(afterMinutes = 15) { timers ->
            assertEquals(listOf(0L, 300_000L, 1_200_000L), timers.all.map { it.remaining(SystemClock.elapsedRealtime()) })
            assertEquals(listOf(false, true, false), timers.all.map { it.isRunning })
        }
    }

    private val CookingTimers.all: List<CookingTimer> get() = timers.value

    /** The phone's uptime stands still in tests, so on a later day it looks like that of a phone restarted meanwhile. */
    private fun whileOpen(afterMinutes: Long = 0, use: (CookingTimers) -> Unit) {
        val open = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val clock = Clock.fixed(NOON + Duration.ofMinutes(afterMinutes), ZoneOffset.UTC)
        val timers = CookingTimers(ApplicationProvider.getApplicationContext<Application>(), store, clock, open)
        runBlocking { timers.load(dish = soup.id) }
        use(timers)
        until { runBlocking { stored.read() }?.map { it.isRunning } == timers.all.map { it.isRunning } }
        open.cancel()
    }

    private companion object {
        val NOON: Instant = Instant.parse("2026-11-23T12:00:00Z")
    }
}
