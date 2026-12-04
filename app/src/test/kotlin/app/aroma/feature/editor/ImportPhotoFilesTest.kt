package app.aroma.feature.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.SocialPosts
import app.aroma.testing.LocalData
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.Executor

/** An import keeps its photos where nothing removes them while it runs, and removes them when it ends. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportPhotoFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val data = LocalData()
    private val imports =
        RecipeImports(
            context,
            RecipeImporter(data.recipes, data.photos, SocialPosts(OkHttpClient()) { "Test browser" }, untitled = { "Rezept" }),
        )

    @Before
    fun setUp() {
        // The test runs each import itself: work queued for one waits here and never starts.
        val held = Executor { }
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration
                .Builder()
                .setExecutor(held)
                .setTaskExecutor(held)
                .build(),
            WorkManagerTestInitHelper.ExecutorsMode.PRESERVE_EXECUTORS,
        )
        ImportNotifications.createChannel(context)
    }

    @After
    fun tearDown() = data.close()

    @Test
    fun `an import keeps copies of its photos until it ends, then deletes them`() =
        runBlocking {
            val prepared = listOf(photo("a"), photo("b"))

            val id = imports.start(ImportRequest("", photos = prepared))

            val kept =
                imports
                    .job(id)
                    .value!!
                    .request.photos
            assertEquals(2, kept.size)
            kept.zip(prepared).forEach { (copy, original) ->
                assertEquals(File(context.noBackupFilesDir, "import-photos/$id"), copy.parentFile)
                assertArrayEquals(original.readBytes(), copy.readBytes())
            }
            assertTrue("the screen keeps its own for another try", prepared.all { it.exists() })

            // Without an AI to read photos, the import fails at once, which is all this test needs.
            imports.run(id, ImportRequest("", photos = kept), System.currentTimeMillis())

            assertTrue(imports.job(id).value?.outcome is ImportOutcome.Failed)
            assertFalse(kept.any { it.exists() })
            assertFalse(File(context.noBackupFilesDir, "import-photos/$id").exists())
        }

    @Test
    fun `the worker keeps the photos with the rest of the request`() {
        val request =
            ImportRequest(
                "https://www.example.com/kartoffelsuppe",
                text = "Omas Rezept",
                useAi = true,
                translateTo = "de-DE",
                photos = listOf(File("/data/import-photos/1/photo-1.jpg"), File("/data/import-photos/1/photo-2.jpg")),
            )

        assertEquals(request, ImportWorker.request(ImportWorker.input(request, startedAt = 1L)))
    }

    @Test
    fun `deleting all data drops the photos of the imports still queued`() =
        runBlocking {
            val id = imports.start(ImportRequest("", photos = listOf(photo("a"))))

            imports.cancelAll()

            assertFalse(File(context.noBackupFilesDir, "import-photos/$id").exists())
        }

    @Test
    fun `a photo is prepared in the cache, and a photo the camera took for it is removed`() =
        runBlocking {
            val taken = newCameraPhoto(context)
            context.contentResolver.openOutputStream(taken)!!.use { out ->
                Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, out)
            }

            val prepared = imports.preparePhoto(taken)

            assertNotNull(prepared)
            assertEquals(File(context.cacheDir, "import-photos"), prepared!!.parentFile)
            assertNotNull(BitmapFactory.decodeFile(prepared.path))
            assertTrue(File(context.cacheDir, "camera").listFiles().isNullOrEmpty())
        }

    /** An import only copies its photos, so any bytes will do. */
    private fun photo(name: String): File = folder.newFile("$name.jpg").apply { writeText("photo $name") }
}
