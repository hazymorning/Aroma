package app.aroma.feature.editor

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.importer.ImportRequest
import app.aroma.testing.LocalData
import app.aroma.testing.importer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.UUID

/** How an import tells that it ended: on its screen when that is open, otherwise in a notification. */
@RunWith(RobolectricTestRunner::class)
class RecipeImportsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val data = LocalData()
    private val imports =
        RecipeImports(context, data.importer())
    private val notifications get() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ImportNotifications.createChannel(context)
    }

    @After
    fun tearDown() = data.close()

    @Test
    fun `an import that ends while nobody looks says how in a notification`() =
        runBlocking {
            val id = UUID.randomUUID()

            // Without an AI to read photos, the import fails at once, which is all this test needs.
            imports.run(id, PHOTOS, System.currentTimeMillis())

            assertTrue(imports.job(id).value?.outcome is ImportOutcome.Failed)
            assertEquals("only the notification of the ended import is left", 1, notifications.size)
        }

    @Test
    fun `an import whose screen is open ends there, without a notification`() =
        runBlocking {
            val id = UUID.randomUUID()
            val screen = launch(Dispatchers.Unconfined) { imports.job(id).collect { } }

            imports.run(id, PHOTOS, System.currentTimeMillis())
            screen.cancel()

            assertTrue(imports.job(id).value?.outcome is ImportOutcome.Failed)
            assertTrue(notifications.isEmpty())
        }

    private companion object {
        val PHOTOS = ImportRequest("", photos = listOf(File("photo.jpg")))
    }
}
