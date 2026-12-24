package app.aroma.data.importer

import android.media.ExifInterface
import app.aroma.core.format.ImportInput
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.ai.ServerReading
import app.aroma.data.sync.ImportStep
import app.aroma.data.sync.ServerImports
import app.aroma.testing.FakeAi
import app.aroma.testing.LocalData
import app.aroma.testing.UnaskedServer
import app.aroma.testing.importer
import app.aroma.testing.jpeg
import app.aroma.testing.testServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class RecipeImporterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val data = LocalData()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val server = testServer { answer(it.also(requests::add)) }
    private val client = OkHttpClient.Builder().dns { InetAddress.getAllByName(server.hostName).toList() }.build()

    @After
    fun tearDown() {
        data.close()
        server.close()
    }

    private val site = "http://www.example.com:${server.port}"
    private val page = "$site/gnocchi"
    private val article = "$site/article"
    private val post = "http://www.instagram.com:${server.port}/p/Embedded/"
    private val previewedPost = "http://www.instagram.com:${server.port}/p/Previewed/"
    private val lockedPost = "http://www.instagram.com:${server.port}/p/Locked/"
    private val readsLinks = UnaskedServer(ServerReading("https://mealie.test", links = true))

    private val photoTakenAtHome: File by lazy {
        folder.newFile().apply {
            writeBytes(jpeg())
            ExifInterface(path).run {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,31/1,12/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                saveAttributes()
            }
        }
    }

    private fun placeIn(photo: File): String? = ExifInterface(photo.path).getAttribute(ExifInterface.TAG_GPS_LATITUDE)

    private suspend fun import(
        request: ImportRequest,
        ai: FakeAi? = null,
        server: ServerImports = UnaskedServer(),
        steps: MutableList<ImportStep> = mutableListOf(),
    ): Recipe = data.importer(client, ai, server).import(UUID.randomUUID().toString(), request) { steps += it }

    private fun failure(request: ImportRequest, ai: FakeAi? = null, server: ServerImports = UnaskedServer()): Any? {
        val error = assertThrows(AromaError::class.java) { runBlocking { import(request, ai, server) } }
        return (error as? AromaError.ImportFailed)?.reason ?: (error as? AromaError.AiFailed)?.reason
    }

    private fun assertGnocchi(recipe: Recipe) {
        assertEquals("Tomaten-Gnocchi", recipe.name)
        assertEquals(listOf("500 g Gnocchi", "250 g Kirschtomaten"), recipe.ingredients.map { it.note })
        assertEquals(listOf("Gnocchi braten.", "Tomaten dazu."), recipe.steps.map { it.text })
    }

    @Test
    fun `a text becomes a recipe with its ingredients and steps, the link pasted with it kept as its source`() =
        runBlocking {
            val pasted = ImportInput.of("$CAPTION\n\n(Von $page)")

            val recipe = import(ImportRequest(pasted.link.orEmpty(), text = pasted.text))

            assertGnocchi(recipe)
            assertEquals(page, recipe.sourceUrl)
            assertTrue("nothing was asked of the web", requests.isEmpty())
        }

    @Test
    fun `a post becomes one recipe from its caption, with its link and its photo, kept without what the camera wrote into it`() =
        runBlocking {
            val steps = mutableListOf<ImportStep>()

            val recipe = import(ImportRequest(post), steps = steps)

            assertGnocchi(recipe)
            assertEquals(post, recipe.sourceUrl)
            val photo = checkNotNull(recipe.photo)
            assertNotNull(placeIn(photoTakenAtHome))
            PhotoSize.entries.forEach { assertNull(placeIn(data.photos.file(photo, it))) }
            assertEquals(listOf(ImportStep.ReadingPost, ImportStep.AddingPhoto, ImportStep.Saving), steps)
        }

    @Test
    fun `a post is read from its link preview where nothing else shows its caption`() =
        runBlocking {
            val recipe = import(ImportRequest(previewedPost))

            assertGnocchi(recipe)
            assertNotNull(recipe.photo)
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
            assertNotNull(recipe.photo)
            assertEquals(listOf(ImportStep.LoadingPage, ImportStep.ReadingRecipe, ImportStep.AddingPhoto, ImportStep.Saving), steps)
            assertTrue(ai.requests.isEmpty())
        }

    @Test
    fun `the page a link leads to becomes the source, without what would track the cook`() =
        runBlocking {
            assertEquals(page, import(ImportRequest("$site/newsletter")).sourceUrl)
        }

    @Test
    fun `a page the AI reads or translates keeps its link, photo, nutrition values and a time in words`() =
        runBlocking {
            val answer = Recipe(id = "", name = "Gnocchi with sage", steps = listOf(Step("1", text = "Boil.")))
            listOf(ImportRequest(page, useAi = true), ImportRequest(page, translateTo = "en")).forEach { request ->
                val recipe = import(request, FakeAi { answer })

                assertEquals("Gnocchi with sage", recipe.name)
                assertEquals(page, recipe.sourceUrl)
                assertNotNull(recipe.photo)
                assertEquals(listOf(NutritionValue(NutritionKind.Calories, "512 kcal")), recipe.nutrition)
                assertEquals(RecipeTime(text = "über Nacht"), recipe.totalTime)
            }
        }

    @Test
    fun `each way that finds no recipe says why, and leaves nothing behind`() =
        runBlocking {
            assertEquals(Reason.PostUnreadable, failure(ImportRequest(lockedPost)))
            assertEquals(Reason.NoRecipe, failure(ImportRequest(article)))
            assertEquals(Reason.PageUnreachable, failure(ImportRequest("$site/gone")))
            val photos = ImportRequest("", photos = listOf(folder.newFile().apply { writeBytes(jpeg()) }))
            assertEquals(AromaError.AiFailed.Reason.Off, failure(photos))
            assertEquals(Reason.NoRecipeInPhotos, failure(photos, FakeAi()))
            assertEquals(0, data.recipes.count().first())
        }

    @Test
    fun `a photo that can't be read stops the import, as the recipe would miss a page`() {
        val request = ImportRequest("", photos = listOf(folder.newFile(), File(folder.root, "gone.jpg")))

        assertThrows(AromaError.FileFailed::class.java) { runBlocking { import(request, FakeAi()) } }
    }

    @Test
    fun `a page that claims an endless recipe has none, and the AI never gets to read it`() =
        runBlocking {
            val ai = FakeAi()

            assertEquals(Reason.NoRecipe, failure(ImportRequest("$site/endless")))
            assertEquals(Reason.NoRecipe, failure(ImportRequest("$site/endless", useAi = true), ai))
            assertNull(ai.requests.single().recipe)
        }

    @Test
    fun `where the user does not let it, the server reads nothing, and a pasted text never goes there`() =
        runBlocking {
            assertEquals("Zehn Tipps", import(ImportRequest(article, text = "Zehn Tipps"), server = readsLinks).name)
            assertEquals(Reason.NoRecipe, failure(ImportRequest(article), server = UnaskedServer(ServerReading("https://mealie.test"))))
        }

    @Test
    fun `a shared link queued without a tap stays on the phone, even where the server may read links`() =
        assertEquals(Reason.NoRecipe, failure(ImportRequest(article, serverMayRead = false), server = readsLinks))

    private fun answer(request: RecordedRequest): MockResponse =
        when (request.url.encodedPath) {
            "/p/Embedded/embed/captioned/" -> html(embedPage())
            "/p/Previewed/" -> html(previewPage("Koch mit mir on Instagram: &quot;${CAPTION.replace("\n", "&#10;")}&quot;"))
            "/p/Locked/" -> html(previewPage("Login • Instagram"))
            "/newsletter" -> MockResponse(302, headersOf("Location", "$page?utm_source=newsletter"))
            "/gnocchi" -> html(recipePage())
            "/endless" -> html(recipePage(description = "sehr ".repeat(20_000)))
            "/article" -> html("<article><h1>Zehn Tipps für den Wochenmarkt</h1><p>Ein Salat aus allem, was es gibt.</p></article>")
            "/photo.jpg" -> photo()
            else -> MockResponse(404)
        }

    private fun html(body: String) =
        MockResponse(headers = headersOf("Content-Type", "text/html; charset=utf-8"), body = "<html><body>$body</body></html>")

    private fun photo() =
        MockResponse
            .Builder()
            .addHeader("Content-Type", "image/jpeg")
            .body(Buffer().write(photoTakenAtHome.readBytes()))
            .build()

    private fun embedPage() =
        """
        <img class="EmbeddedMediaImage" alt="" src="$site/photo.jpg"><div class="Caption">
        <a class="CaptionUsername" href="/kochmitmir/">kochmitmir</a><br /><br />${CAPTION.replace("\n", "<br />")}
        <div class="CaptionComments"><a href="#">View all comments</a></div></div>
        """.trimIndent()

    private fun previewPage(title: String) =
        """<meta property="og:title" content="$title"><meta property="og:image" content="$site/photo.jpg">"""

    private fun recipePage(description: String = "") =
        """
        <script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Gnocchi mit Salbeibutter",
        "description":"$description","image":"$site/photo.jpg","recipeIngredient":["500 g Gnocchi","60 g Butter","8 Blätter Salbei"],
        "recipeInstructions":[{"@type":"HowToStep","text":"Die Gnocchi kochen."},{"@type":"HowToStep","text":"Die Butter bräunen."}],
        "totalTime":"über Nacht","nutrition":{"calories":"512 kcal"}}</script>
        <article><h1>Gnocchi mit Salbeibutter</h1><p>Die Butter bräunen, bis sie nach Nuss duftet.</p></article>
        """.trimIndent()

    private companion object {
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
