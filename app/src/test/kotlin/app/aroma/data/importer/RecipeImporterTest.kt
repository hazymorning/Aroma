package app.aroma.data.importer

import android.graphics.Bitmap
import app.aroma.core.model.Ingredient
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerReading
import app.aroma.testing.FakeAi
import app.aroma.testing.LocalData
import app.aroma.testing.NoServer
import app.aroma.testing.RecordingServer
import app.aroma.testing.importer
import app.aroma.testing.testServer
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Local imports, with and without AI; failed imports explain why and leave nothing behind. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecipeImporterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val data = LocalData()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** Null makes the post's page redirect to sign-in. */
    @Volatile
    private var caption: String? = CAPTION

    private val server = testServer { answer(it.also(requests::add)) }

    @After
    fun tearDown() {
        data.close()
        server.close()
    }

    private val post get() = "http://www.instagram.com:${server.port}/p/AromaTest02/"
    private val page get() = "http://www.example.com:${server.port}/gnocchi"
    private val article get() = "http://www.example.com:${server.port}/article"

    private fun importer(ai: FakeAi? = null, atServer: ServerImports = NoServer, aiAtServer: Boolean = false): RecipeImporter {
        // Resolve every host to the test server so the post and pages keep their real URLs.
        val client = OkHttpClient.Builder().dns(Dns { InetAddress.getAllByName(server.hostName).toList() }).build()
        return data.importer(client, ai, atServer, aiAtServer)
    }

    private suspend fun import(
        request: ImportRequest,
        ai: FakeAi? = null,
        id: String = UUID.randomUUID().toString(),
        steps: MutableList<ImportStep> = mutableListOf(),
        atServer: ServerImports = NoServer,
        aiAtServer: Boolean = false,
    ) = importer(ai, atServer, aiAtServer).import(id, request) { steps += it }

    private fun failure(request: ImportRequest, ai: FakeAi? = null, atServer: ServerImports = NoServer): AromaError =
        assertThrows(AromaError::class.java) { runBlocking { import(request, ai, atServer = atServer) } }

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
    fun `a web page becomes the recipe it describes, with its photo, and without AI, though there is one`() =
        runBlocking {
            val ai = FakeAi()
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(page), ai, steps = steps)

            assertEquals("Gnocchi mit Salbeibutter", recipe.name)
            assertEquals(listOf("500 g Gnocchi", "60 g Butter", "8 Blätter Salbei"), recipe.ingredients.map { it.note })
            assertEquals(2, recipe.steps.size)
            assertEquals(page, recipe.sourceUrl)
            assertTrue(recipe.photo != null)
            assertEquals(listOf(ImportStep.LoadingPage, ImportStep.ReadingRecipe, ImportStep.AddingPhoto, ImportStep.Saving), steps)
            assertTrue(ai.requests.isEmpty())
        }

    @Test
    fun `each way that finds no recipe says why, and leaves nothing behind`() =
        runBlocking {
            caption = null
            assertEquals(Reason.PostUnreadable, (failure(ImportRequest(post)) as AromaError.ImportFailed).reason)
            assertEquals(Reason.NoRecipe, (failure(ImportRequest(article)) as AromaError.ImportFailed).reason)
            val gone = ImportRequest("http://www.example.com:${server.port}/gone")
            assertEquals(Reason.PageUnreachable, (failure(gone) as AromaError.ImportFailed).reason)
            val photos = ImportRequest("", photos = listOf(photo()))
            assertEquals(AromaError.AiFailed.Reason.Off, (failure(photos) as AromaError.AiFailed).reason)
            assertEquals(Reason.NoRecipeInPhotos, (failure(photos, FakeAi()) as AromaError.ImportFailed).reason)
            assertEquals(0, data.recipes.count().first())
        }

    @Test
    fun `where the user does not let it, the server reads nothing, and a pasted text never goes there`() =
        runBlocking {
            val closed = RecordingServer(data, ServerReading("https://mealie.test"))
            val failed = failure(ImportRequest(article), atServer = closed) as AromaError.ImportFailed
            val open = RecordingServer(data)

            import(ImportRequest(article, text = "Zehn Tipps für den Markt"), atServer = open)

            assertEquals(Reason.NoRecipe, failed.reason)
            assertTrue(closed.asked.isEmpty())
            assertTrue(open.asked.isEmpty())
        }

    @Test
    fun `a shared link queued without a tap stays on the phone, even where the server may read links`() =
        runBlocking {
            val open = RecordingServer(data)

            val failed = failure(ImportRequest(article, serverMayRead = false), atServer = open) as AromaError.ImportFailed

            assertEquals(Reason.NoRecipe, failed.reason)
            assertTrue(open.asked.isEmpty())
        }

    /** A minimal recipe as the AI would return it. */
    private fun read(name: String): Recipe =
        Recipe(
            id = "",
            name = name,
            ingredients = listOf(Ingredient(UUID.randomUUID().toString(), note = "500 g Gnocchi")),
            steps = listOf(Step(UUID.randomUUID().toString(), text = "Kochen.")),
        )

    private fun answer(request: RecordedRequest): MockResponse =
        when (request.url.encodedPath) {
            "/p/AromaTest02/embed/captioned/" -> {
                html(caption?.let(::embedPage).orEmpty())
            }

            "/p/AromaTest02/" -> {
                html(caption?.let(::postPage).orEmpty())
            }

            "/gnocchi" -> {
                html(RECIPE_PAGE.replace("PHOTO", "http://www.example.com:${server.port}/photo.jpg"))
            }

            "/article" -> {
                html(ARTICLE)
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

    /** The post's embed page as Instagram serves it to Aroma, with caption and photo. */
    private fun embedPage(caption: String) =
        """<img class="EmbeddedMediaImage" alt="" src="http://www.instagram.com:${server.port}/photo.jpg">""" +
            """<div class="Caption"><a class="CaptionUsername" href="/kochmitmir/">kochmitmir</a><br /><br />""" +
            caption.replace("&", "&amp;").replace("<", "&lt;").replace("\n", "<br />") +
            """<div class="CaptionComments"><a href="#">View all comments</a></div></div>"""

    /** The post's page, with the caption only in the link preview's og:title. */
    private fun postPage(caption: String) =
        """<meta property="og:title" content="Koch mit mir on Instagram: &quot;${caption.replace("\n", "&#10;")}&quot;">""" +
            """<meta property="og:image" content="http://www.instagram.com:${server.port}/photo.jpg">"""

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    /** A JPEG file, as the import screen prepares one. */
    private fun photo(): File = folder.newFile().apply { writeBytes(jpeg()) }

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

        val RECIPE_PAGE =
            """
            <script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Gnocchi mit Salbeibutter",
            "image":"PHOTO","recipeIngredient":["500 g Gnocchi","60 g Butter","8 Blätter Salbei"],
            "recipeInstructions":[{"@type":"HowToStep","text":"Die Gnocchi kochen."},{"@type":"HowToStep","text":"Die Butter bräunen."}]}</script>
            <article><h1>Gnocchi mit Salbeibutter</h1><p>Die Butter bräunen, bis sie nach Nuss duftet.</p></article>
            """.trimIndent()

        val ARTICLE =
            """
            <article><h1>Zehn Tipps für den Wochenmarkt</h1><p>Ein Salat aus allem, was es gibt.</p></article>
            """.trimIndent()
    }
}
