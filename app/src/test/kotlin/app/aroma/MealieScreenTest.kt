package app.aroma

import android.app.Application
import android.text.format.DateUtils
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncProgress
import app.aroma.data.sync.SyncStatus
import app.aroma.data.sync.SyncStopReason
import app.aroma.data.sync.mealie.withPortionWork
import app.aroma.feature.settings.MealieActions
import app.aroma.feature.settings.MealieScreen
import app.aroma.feature.settings.MealieUiState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.TABULAR
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-w411dp-h891dp-port")
class MealieScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val account = SyncAccount("https://mealie.example.org", "Cook", "2.0")
    private val lastSynced = Instant.parse("2024-03-15T15:30:00Z")

    @Test
    fun manualPauseKeepsConfirmedProgressAndCanContinue() {
        var continues = 0
        show(SyncPause.Manual, MealieActions(onSyncNow = { continues++ }), stoppedWork(WorkInfo.STOP_REASON_DEVICE_STATE))

        val date = DateUtils.formatDateTime(
            ApplicationProvider.getApplicationContext<Application>(),
            lastSynced.toEpochMilli(),
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
        for (label in listOf(
            "Last successful sync",
            date,
            "Paused manually",
            "Download recipes",
            "8 recipes found",
            "3 recipes checked",
            "1 recipe added",
            "1 recipe updated",
            "1 recipe unchanged",
            "About 10 recipes in total",
        )) {
            compose.onNodeWithWords(label).performScrollTo().assertIsDisplayed()
        }

        compose.onNodeWithWords("Continue").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, continues) }
    }

    @Test
    fun androidPauseWithoutKnownReasonSaysSo() {
        show(null, MealieActions(), stoppedWork(WorkInfo.STOP_REASON_UNKNOWN))

        compose.onNodeWithWords("Android paused background work without reporting a reason.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun androidPauseShowsDeviceStateFromCancelledJob() {
        show(null, MealieActions(), stoppedWork(WorkInfo.STOP_REASON_DEVICE_STATE))

        compose.onNodeWithWords("Android paused background work because of the device’s current state.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun androidPauseShowsTheReportedTimeLimit() {
        val work = stoppedWork(WorkInfo.STOP_REASON_TIMEOUT)
        assertEquals(SyncStopReason.TimeLimit, progress().withPortionWork(work, sdkInt = 31).stopReason)
        show(null, MealieActions(), work)

        compose.onNodeWithWords("Android stopped background work because it reached its time limit.").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun changeAddressKeepsTheCurrentAccountUntilSignIn() {
        var address = ""
        var disconnected = false
        show(SyncPause.Manual, MealieActions(onAddressChange = { address = it }, onDisconnect = { disconnected = true }))
        compose.onNodeWithWords("Change server address").performScrollTo().performClick()
        compose.onNodeWithWords("Sign in to the same Mealie account and group at the new address to keep your sync progress.")
            .performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(account.address, address)
            assertEquals(false, disconnected)
        }
    }

    @Test
    fun scopeChangeOffersSignInToOriginalAccountAndKeepsProgress() {
        val scopeChanged = SyncPause.entries.firstOrNull { it.name == "ScopeChanged" }
        var address = ""
        show(scopeChanged, MealieActions(onAddressChange = { address = it }))

        compose.onNodeWithWords("8 recipes found").performScrollTo().assertIsDisplayed()
        compose.onNodeWithWords("Sign in to the original Mealie account and group to continue.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithWords("Sign in again").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(account.address, address) }
    }

    @Test
    fun olderAndroidShowsSystemPauseWithoutAReasonCode() {
        val progress = progress().withPortionWork(stoppedWork(WorkInfo.STOP_REASON_DEVICE_STATE), sdkInt = 30)

        assertEquals(SyncPause.Android, progress.pause)
        assertNull(progress.stopReason)
    }

    @Test
    fun expiredCredentialsOpenSignInWithoutDisconnecting() {
        var address = ""
        var disconnects = 0
        show(
            SyncPause.Authentication,
            MealieActions(onAddressChange = { address = it }, onDisconnect = { disconnects++ }),
        )

        compose.onNodeWithWords("Sign in again").performScrollTo().performClick()
        compose.onNodeWithWords("Continue").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(account.address, address)
            assertEquals(0, disconnects)
        }
    }

    @Test
    fun runningSyncShowsCountersOnlyAsTheyBecomePositive() {
        val progress = mutableStateOf(SyncProgress(SyncPhase.Catalog, listed = 0, processed = 0, saved = 0, estimated = 0))
        compose.setContent {
            AromaTheme(darkTheme = false) {
                MealieScreen(MealieUiState(status = SyncStatus(account = account, running = true, progress = progress.value)), MealieActions())
            }
        }

        val resources = ApplicationProvider.getApplicationContext<Application>().resources
        for (resource in listOf(R.plurals.mealie_sync_listed, R.plurals.mealie_sync_processed, R.plurals.mealie_sync_saved, R.plurals.mealie_sync_estimated)) {
            val counter = resources.getQuantityString(resource, 0, 0)
            compose.onNodeWithWords(counter, useUnmergedTree = true).assertDoesNotExist()
        }

        val pause = compose.onNodeWithWords("Pause")
        val before = pause.fetchSemanticsNode().boundsInRoot.top
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { progress.value = progress.value.copy(listed = 1) }
        val positions = List(8) {
            compose.mainClock.advanceTimeByFrame()
            pause.fetchSemanticsNode().boundsInRoot.top
        }
        compose.mainClock.advanceTimeBy(Motion.STATE.toLong())
        val after = pause.fetchSemanticsNode().boundsInRoot.top
        assertTrue("The counter should open space gradually: $before, $positions, $after", positions.any { it > before && it < after })
        compose.onNodeWithWords("1 recipe found").assertIsDisplayed()

        compose.runOnIdle { progress.value = progress.value.copy(listed = 2) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        compose.onNodeWithWords("2 recipes found").assertIsDisplayed()
        compose.onNodeWithWords("1 recipe found").assertDoesNotExist()
        compose.mainClock.autoAdvance = true

        compose.runOnIdle { progress.value = progress.value.copy(phase = SyncPhase.Incoming, listed = 12, processed = 1) }
        for (label in listOf("Download recipes", "12 recipes found", "1 recipe checked")) {
            compose.onNodeWithWords(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithWords("Read recipe catalog", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithWords("1 recipe found", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-w200dp-h891dp-port")
    fun longPhaseAndCounterWrap() {
        val progress = mutableStateOf(SyncProgress(SyncPhase.Organizers, listed = 0, processed = 0, saved = 0, estimated = Int.MAX_VALUE - 1))
        compose.setContent {
            AromaTheme(darkTheme = false) {
                val state = MealieUiState(status = SyncStatus(account = account, running = true, progress = progress.value))
                MealieScreen(state, MealieActions())
            }
        }

        val phase = textLayout("Sync categories, tags and tools")
        val before = "About 2147483646 recipes in total"
        val estimate = textLayout(before)
        assertTrue(phase.lineCount > 1 && !phase.hasVisualOverflow)
        assertTrue(estimate.lineCount > 1 && !estimate.hasVisualOverflow)
        assertEquals(TABULAR, estimate.layoutInput.style.fontFeatureSettings)

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { progress.value = progress.value.copy(estimated = Int.MAX_VALUE) }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(80)
        val updated = textLayout("About 2147483647 recipes in total")
        compose.onNodeWithWords(before, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(estimate.lineCount, updated.lineCount)
        assertTrue(!updated.hasVisualOverflow)
    }

    private fun textLayout(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithWords(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun progress(pause: SyncPause? = null) =
        SyncProgress(SyncPhase.Incoming, listed = 8, processed = 3, saved = 2, estimated = 10, pause = pause, added = 1, updated = 1, unchanged = 1)

    private fun stoppedWork(reason: Int) = WorkInfo(UUID.randomUUID(), WorkInfo.State.CANCELLED, emptySet(), stopReason = reason)

    private fun show(pause: SyncPause?, actions: MealieActions, work: WorkInfo? = null) {
        val progress = progress(pause).withPortionWork(work)
        val state = MealieUiState(status = SyncStatus(account = account, lastSynced = lastSynced, progress = progress))
        compose.setContent { AromaTheme(darkTheme = false) { MealieScreen(state, actions) } }
    }
}
