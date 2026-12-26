package app.aroma.data.sync.mealie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.testing.FakeMealie
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@RunWith(ParameterizedRobolectricTestRunner::class)
abstract class MealieTest(version: FakeMealie.Version) {
    @get:Rule
    val folder = TemporaryFolder()

    protected val context: Context = ApplicationProvider.getApplicationContext()
    protected val mealie = FakeMealie(version)
    private val anHourAfterMealie = Instant.parse("2026-11-23T18:30:00Z")
    private val phones = mutableListOf<SyncPhone>()

    @Before
    fun startWorkManager() =
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())

    @After
    fun close() {
        phones.forEach { it.close() }
        mealie.close()
        assertEquals("Mealie knew everything it was asked for", emptyList<String>(), mealie.problems)
    }

    protected suspend fun phone(): SyncPhone =
        SyncPhone("phone${phones.size}", folder.root, SteppingClock(anHourAfterMealie)).also {
            phones += it
            it.signIn()
        }

    protected suspend fun SyncPhone.signIn() = signIn(mealie.url, mealie.email, mealie.password)

    protected suspend fun until(done: suspend () -> Boolean) = withTimeout(20.seconds) { while (!done()) delay(20.milliseconds) }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "Mealie {0}")
        fun versions() = FakeMealie.Version.entries.map { arrayOf(it) }
    }
}
