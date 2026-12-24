package app.aroma.feature.editor

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.Data
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import app.aroma.core.model.RecipeQuery
import app.aroma.data.importer.ImportRequest
import app.aroma.testing.LocalData
import app.aroma.testing.importer
import app.aroma.testing.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class QueuedImportsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val data = LocalData()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val imports = RecipeImports(context, scope, data.recipes, data.importer())

    @Before
    fun setUp() {
        val waiting = Executor {}
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration
                .Builder()
                .setExecutor(waiting)
                .setTaskExecutor(waiting)
                .build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        data.close()
    }

    @Test
    fun `an import that Aroma 1_6 left waiting adds its recipe, and only once if it runs again`() =
        runBlocking {
            val id = UUID.randomUUID()

            repeat(2) { imports.run(id, workDataOf("url" to "", "text" to SOUP, "photos" to emptyArray<String>(), "startedAt" to 0L)) }

            assertEquals(listOf("Linsensuppe"), data.recipes.read(RecipeQuery()).map { it.name })
        }

    @Test
    fun `a text of any length is read to its end`() =
        runBlocking {
            val id = imports.start(ImportRequest("", text = SOUP + " Rühren.".repeat(5_000) + " Servieren."))

            imports.run(UUID.fromString(id), Data.EMPTY)

            val steps = checkNotNull(data.recipes.get(id)).steps
            assertTrue(steps.last().text.endsWith("Rühren. Servieren."))
        }

    @Test
    fun `an import has its photos also when the page they were picked on is left at once`() {
        val picked = File(context.cacheDir, "picked.jpg").apply { writeText("Suppe") }

        val id = imports.start(ImportRequest("", photos = listOf(picked)))
        imports.discard(listOf(picked))

        until { !picked.exists() }
        assertEquals("Suppe", File(context.noBackupFilesDir, "import-photos/$id/photo-1.jpg").readText())
    }

    private companion object {
        const val SOUP = "Linsensuppe\n\nZutaten:\n200 g Linsen\n\nZubereitung:\nLinsen kochen."
    }
}
