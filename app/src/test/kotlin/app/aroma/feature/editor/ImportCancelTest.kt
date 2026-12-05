package app.aroma.feature.editor

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import app.aroma.testing.FakeAi
import app.aroma.testing.LocalData
import app.aroma.testing.importer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** An import the user stops ends at once, as if it had never started, and the imports queued behind it go on. */
@RunWith(RobolectricTestRunner::class)
class ImportCancelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val data = LocalData()

    /** The AI answers only once a test lets it, and is told when it has been asked. */
    private val asked = CompletableDeferred<Unit>()
    private val ai =
        FakeAi {
            asked.complete(Unit)
            awaitCancellation()
        }
    private val imports = RecipeImports(context, data.importer(ai = ai))

    @Before
    fun setUp() = ImportNotifications.createChannel(context)

    @After
    fun tearDown() = data.close()

    private fun withAi() = ImportRequest("", text = "Linsensuppe\n200 g Linsen", useAi = true)

    @Test
    fun `an import under way stops as soon as the user says so, and leaves nothing behind`() =
        runBlocking {
            val id = UUID.randomUUID()
            val folder = File(context.noBackupFilesDir, "import-photos/$id").apply { mkdirs() }
            val running = async(Dispatchers.Default) { imports.run(id, withAi(), System.currentTimeMillis()) }
            withTimeout(TIMEOUT_MILLIS) { asked.await() }
            assertEquals(listOf(ImportStep.ReadingRecipe), imports.job(id).value?.steps)

            imports.cancel(id)
            withTimeout(TIMEOUT_MILLIS) { running.await() }

            assertNull("the screen shows the form again", imports.job(id).value)
            assertEquals(0, data.recipes.count().first())
            assertFalse(folder.exists())
        }

    @Test
    fun `an import stopped before it started never starts, and the next one runs`() =
        runBlocking {
            val stopped = UUID.randomUUID()
            imports.cancel(stopped)

            imports.run(stopped, withAi(), System.currentTimeMillis())
            assertNull(imports.job(stopped).value)
            assertTrue("the AI was never asked", ai.requests.isEmpty())

            val next = UUID.randomUUID()
            imports.run(next, ImportRequest("", text = "Linsensuppe\n\nZutaten:\n200 g Linsen"), System.currentTimeMillis())
            assertTrue(imports.job(next).value?.outcome is ImportOutcome.Added)
        }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
    }
}
