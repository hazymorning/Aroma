package app.aroma.data.importer

import android.graphics.Bitmap
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.sync.ServerImports
import app.aroma.data.sync.ServerReading
import app.aroma.data.sync.ServerSource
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
import org.junit.Assert.assertNull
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
    fun `run again for the same import, as after Android ended the app, it finds the recipe saved before`() =
        runBlocking {
            val id = UUID.randomUUID().toString()
            val first = import(ImportRequest("", text = CAPTION), id = id)
            val asked = requests.size

            val again = import(ImportRequest(post), id = id)

            assertEquals(first, again)
            assertEquals(asked, requests.size)
            assertEquals(1, data.recipes.count().first())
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
    fun `a page the phone finds no recipe in is read by the server, where the user lets it`() =
        runBlocking {
            val mealie = RecordingServer(data)
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(article), steps = steps, atServer = mealie)

            assertEquals(listOf(ServerSource(url = article)), mealie.asked)
            assertEquals("Vom Server", recipe.name)
            assertEquals(article, recipe.sourceUrl)
            assertEquals(listOf(ImportStep.LoadingPage, ImportStep.ReadingRecipe, ImportStep.ToServer), steps)
        }

    @Test
    fun `where the server cannot say why it found no recipe either, the user is told what the phone found`() =
        runBlocking {
            val unreachable = RecordingServer(data) { throw AromaError.Offline() }
            val gone = ImportRequest("http://www.example.com:${server.port}/gone")

            assertEquals(Reason.PageUnreachable, (failure(gone, atServer = unreachable) as AromaError.ImportFailed).reason)
            val empty = RecordingServer(data) { throw AromaError.ImportFailed(Reason.VideoUnavailable) }
            assertEquals(Reason.VideoUnavailable, (failure(gone, atServer = empty) as AromaError.ImportFailed).reason)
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

    @Test
    fun `with the AI at the server, a page goes there as its link, translated as asked, and the phone does not load it`() =
        runBlocking {
            val mealie = RecordingServer(data)

            import(ImportRequest(page, useAi = true, translateTo = "en-GB"), atServer = mealie, aiAtServer = true)

            assertEquals(listOf(ServerSource(url = page, ai = true, translateTo = "en-GB")), mealie.asked)
            assertTrue(requests.none { it.url.encodedPath == "/gnocchi" })
        }

    @Test
    fun `with the AI at the server, a post's caption read on the phone goes there, and the post's photo is the recipe's`() =
        runBlocking {
            val mealie = RecordingServer(data)
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(post, useAi = true), steps = steps, atServer = mealie, aiAtServer = true)

            assertEquals(listOf(ServerSource(text = CAPTION, ai = true)), mealie.asked)
            assertEquals(post, recipe.sourceUrl)
            assertTrue(recipe.photo != null)
            assertEquals(listOf(ImportStep.ReadingPost, ImportStep.ToServer, ImportStep.AddingPhoto), steps)
        }

    @Test
    fun `with AI, a page's words go to the AI with the recipe it describes, and the AI's recipe keeps the page's photo`() =
        runBlocking {
            val ai = FakeAi { read("Gnocchi in Salbeibutter") }

            val recipe = import(ImportRequest(page, useAi = true), ai)

            val asked = ai.requests.single()
            assertEquals("Gnocchi mit Salbeibutter", asked.recipe?.name)
            assertTrue(asked.text.contains("Die Butter bräunen"))
            assertEquals(page, asked.source)
            assertEquals("Gnocchi in Salbeibutter", recipe.name)
            assertEquals(page, recipe.sourceUrl)
            assertTrue(recipe.photo != null)
        }

    @Test
    fun `with AI, a page that describes no recipe is read whole by the AI`() =
        runBlocking {
            val ai = FakeAi { read("Marktsalat") }

            val recipe = import(ImportRequest(article, useAi = true), ai)

            val asked = ai.requests.single()
            assertNull(asked.recipe)
            assertTrue(asked.text.startsWith("Zehn Tipps"))
            assertEquals("Marktsalat", recipe.name)
            assertEquals(article, recipe.sourceUrl)
        }

    @Test
    fun `an AI that finds nothing in a page leaves the recipe the page describes`() =
        runBlocking {
            val recipe = import(ImportRequest(page, useAi = true), FakeAi())

            assertEquals("Gnocchi mit Salbeibutter", recipe.name)
        }

    @Test
    fun `with AI, a text is read by it, to be filed under the categories and tags there are, in the language asked for`() =
        runBlocking {
            data.organizers.create(OrganizerKind.Category, "Hauptgericht")
            data.organizers.create(OrganizerKind.Tag, "schnell")
            val ai = FakeAi { read("Tomato gnocchi") }
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest("", text = CAPTION, useAi = true, translateTo = "en-GB"), ai, steps = steps)

            val asked = ai.requests.single()
            assertEquals(CAPTION, asked.text)
            assertEquals("en-GB", asked.language)
            assertEquals(listOf("Hauptgericht"), asked.categories)
            assertEquals(listOf("schnell"), asked.tags)
            assertEquals("Tomato gnocchi", recipe.name)
            assertEquals("translated in the same go", listOf(ImportStep.ReadingRecipe, ImportStep.Saving), steps)
        }

    @Test
    fun `a recipe read without AI is translated by it on its own`() =
        runBlocking {
            val ai = FakeAi { request -> request.recipe?.copy(name = "Gnocchi with sage butter") }
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(page, translateTo = "en-GB"), ai, steps = steps)

            val asked = ai.requests.single()
            assertEquals("Gnocchi mit Salbeibutter", asked.recipe?.name)
            assertEquals("en-GB", asked.language)
            assertEquals("Gnocchi with sage butter", recipe.name)
            assertTrue(ImportStep.Translating in steps)
        }

    @Test
    fun `a text to translate, but not to read with AI, is read on the phone and translated by the AI on its own`() =
        runBlocking {
            val ai = FakeAi { request -> request.recipe?.copy(name = "Tomato gnocchi") }

            val recipe = import(ImportRequest("", text = CAPTION, translateTo = "en-GB"), ai)

            val asked = ai.requests.single()
            assertEquals("Tomaten-Gnocchi", asked.recipe?.name)
            assertEquals("", asked.text)
            assertEquals("Tomato gnocchi", recipe.name)
        }

    @Test
    fun `photos are read by the AI, their bytes as they were prepared`() =
        runBlocking {
            val photo = photo()
            val ai = FakeAi { read("Rotkohl") }
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest("", photos = listOf(photo)), ai, steps = steps)

            assertTrue(
                ai.requests
                    .single()
                    .photos
                    .single()
                    .contentEquals(photo.readBytes()),
            )
            assertEquals("Rotkohl", recipe.name)
            assertEquals(listOf(ImportStep.ReadingPhotos, ImportStep.Saving), steps)
        }

    @Test
    fun `what goes wrong with the AI is told as it is, and nothing is saved`() =
        runBlocking {
            val ai = FakeAi { throw AromaError.AiFailed(AromaError.AiFailed.Reason.KeyRejected) }

            val failed = failure(ImportRequest("", text = CAPTION, useAi = true), ai)

            assertEquals(AromaError.AiFailed.Reason.KeyRejected, (failed as AromaError.AiFailed).reason)
            assertEquals(0, data.recipes.count().first())
        }

    @Test
    fun `what comes from elsewhere is kept tidy, without emoji and stray spaces`() =
        runBlocking {
            val ai =
                FakeAi {
                    Recipe(
                        id = "",
                        name = "  Pfannkuchen 🥞 ",
                        description = "Fluffig!\n\n\n\nFür  alle.",
                        ingredients = listOf(Ingredient("1", quantity = 2.0, food = IngredientFood("Eier"), note = " verquirlt  🥚")),
                        steps = listOf(Step("2", text = "Alles   verrühren. ✨"), Step("3", text = "  ")),
                    )
                }

            val recipe = import(ImportRequest("", text = CAPTION, useAi = true), ai)

            assertEquals("Pfannkuchen", recipe.name)
            assertEquals("Fluffig!\n\nFür alle.", recipe.description)
            assertEquals("verquirlt", recipe.ingredients.single().note)
            assertEquals(listOf("Alles verrühren."), recipe.steps.map { it.text })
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
