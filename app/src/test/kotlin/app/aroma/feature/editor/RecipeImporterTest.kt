package app.aroma.feature.editor

import android.graphics.Bitmap
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import app.aroma.data.importer.RecipeImporter
import app.aroma.data.importer.SocialPosts
import app.aroma.testing.LocalData
import app.aroma.testing.mealieServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.Dns
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Imports on the phone: from a text and from a social media post, each into one recipe of its own. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipeImporterTest {
    private val data = LocalData()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** The post's caption; without one, its page sends visitors to sign in. */
    @Volatile
    private var caption: String? = CAPTION

    private val server = mealieServer { answer(it.also(requests::add)) }

    @After
    fun tearDown() {
        data.close()
        server.close()
    }

    private val post get() = "http://www.instagram.com:${server.port}/p/AromaTest02/"

    private fun importer(): RecipeImporter {
        // Every host is the test server, so the post keeps its real address.
        val client = OkHttpClient.Builder().dns(Dns { InetAddress.getAllByName(server.hostName).toList() }).build()
        return RecipeImporter(data.recipes, data.photos, SocialPosts(client) { "Test browser" }, untitled = { "Rezept" })
    }

    private suspend fun import(
        request: ImportRequest,
        id: String = UUID.randomUUID().toString(),
        steps: MutableList<ImportStep> = mutableListOf(),
    ) = importer().import(id, request) { steps += it }

    private fun failure(request: ImportRequest): AromaError.ImportFailed =
        assertThrows(AromaError.ImportFailed::class.java) { runBlocking { import(request) } }

    @Test
    fun `a text becomes a recipe with its ingredients and steps, the link pasted with it kept as its source`() =
        runBlocking {
            val recipe = import(ImportRequest(PAGE, text = CAPTION))

            assertEquals("Tomaten-Gnocchi", recipe.name)
            assertEquals(listOf("500 g Gnocchi", "250 g Kirschtomaten"), recipe.ingredients.map { it.note })
            assertEquals(listOf("Gnocchi braten.", "Tomaten dazu."), recipe.steps.map { it.text })
            assertEquals(PAGE, recipe.sourceUrl)
            assertTrue("nothing was asked of the web", requests.isEmpty())
        }

    @Test
    fun `a post becomes one recipe from its caption, with its link and its photo, kept without what the camera wrote into it`() =
        runBlocking {
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(post), steps = steps)

            assertEquals("Tomaten-Gnocchi", recipe.name)
            assertEquals(post, recipe.sourceUrl)
            val photo = checkNotNull(recipe.photo)
            assertTrue(PhotoSize.entries.all { data.photos.has(photo, it) })
            assertEquals(listOf(ImportStep.ReadingPost, ImportStep.AddingPhoto, ImportStep.Saving), steps)
        }

    @Test
    fun `run again for the same import, as after Android ended the app, it finds the recipe saved before`() =
        runBlocking {
            val id = UUID.randomUUID().toString()
            val first = import(ImportRequest("", text = CAPTION), id)
            val asked = requests.size

            val again = import(ImportRequest(post), id)

            assertEquals(first, again)
            assertEquals(asked, requests.size)
            assertEquals(1, data.recipes.count().first())
        }

    @Test
    fun `a post the phone may not see, a link with no post and photos without an AI each say why, and leave nothing behind`() =
        runBlocking {
            caption = null
            assertEquals(Reason.PostUnreadable, failure(ImportRequest(post)).reason)
            assertEquals(Reason.NoRecipe, failure(ImportRequest(PAGE)).reason)
            assertEquals(Reason.AiOff, failure(ImportRequest("", photos = listOf(File("photo.jpg")))).reason)
            assertEquals(0, data.recipes.count().first())
        }

    private fun answer(request: RecordedRequest): MockResponse =
        when (request.url.encodedPath) {
            "/p/AromaTest02/embed/captioned/" -> {
                html(caption?.let(::embedPage).orEmpty())
            }

            "/p/AromaTest02/" -> {
                html(caption?.let(::postPage).orEmpty())
            }

            "/photo.jpg" -> {
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "image/jpeg")
                    .body(Buffer().write(jpeg()))
                    .build()
            }

            else -> {
                MockResponse.Builder().code(NOT_FOUND).build()
            }
        }

    private fun html(body: String) =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .body("<html><body>$body</body></html>")
            .build()

    /** The post's embed as Instagram serves it to Aroma: the caption and the photo in the page. */
    private fun embedPage(caption: String) =
        """<img class="EmbeddedMediaImage" alt="" src="http://www.instagram.com:${server.port}/photo.jpg">""" +
            """<div class="Caption"><a class="CaptionUsername" href="/kochmitmir/">kochmitmir</a><br /><br />""" +
            caption.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br />") +
            """<div class="CaptionComments"><a href="#">View all comments</a></div></div>"""

    /** The post's page as Instagram shows it: the caption in the link preview, framed by the platform. */
    private fun postPage(caption: String) =
        """<meta property="og:title" content="Koch mit mir on Instagram: &quot;${caption.replace("\n", "&#10;")}&quot;">""" +
            """<meta property="og:image" content="http://www.instagram.com:${server.port}/photo.jpg">"""

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    private companion object {
        const val PAGE = "https://www.example.com/gnocchi"
        const val NOT_FOUND = 404
        const val PHOTO_WIDTH = 64
        const val PHOTO_HEIGHT = 48
        const val QUALITY = 90

        val CAPTION =
            """
            Tomaten-Gnocchi

            Zutaten:
            - 500 g Gnocchi
            - 250 g Kirschtomaten

            Zubereitung:
            1. Gnocchi braten.
            2. Tomaten dazu.
            """.trimIndent()
    }
}
