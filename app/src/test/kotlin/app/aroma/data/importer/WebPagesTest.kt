package app.aroma.data.importer

import app.aroma.testing.testServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** What an import loads from the web, as the phone's browser asks for it, and only what is no larger than a page or a photo. */
class WebPagesTest {
    private val answers = ConcurrentHashMap<String, MockResponse>()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val server =
        testServer { request ->
            requests += request
            answers[request.url.encodedPath] ?: MockResponse.Builder().code(NOT_FOUND).build()
        }
    private val pages = WebPages(OkHttpClient()) { "Test browser (Küche)" }

    @After
    fun tearDown() = server.close()

    private fun link(path: String) = server.url(path).toString()

    private fun html(body: String, type: String? = "text/html; charset=utf-8") =
        MockResponse
            .Builder()
            .apply { type?.let { addHeader("Content-Type", it) } }
            .body(body)
            .build()

    @Test
    fun `a page is loaded as the browser asks for it, and kept with the address it ended up at`() =
        runBlocking {
            answers["/old"] =
                MockResponse
                    .Builder()
                    .code(MOVED)
                    .addHeader("Location", "/gnocchi")
                    .build()
            answers["/gnocchi"] = html("<h1>Gnocchi</h1>")

            val page = pages.page(link("/old"))!!

            assertEquals("<h1>Gnocchi</h1>", page.bytes.decodeToString())
            assertEquals(Charsets.UTF_8, page.charset)
            assertEquals(link("/gnocchi"), page.address)
            val asked = requests.last()
            assertEquals("Test browser (Kche)", asked.headers["User-Agent"])
            assertTrue(asked.headers["Accept-Language"]!!.isNotBlank())
        }

    @Test
    fun `a page without a type is read as one, anything but a page is not`() =
        runBlocking {
            answers["/plain"] = html("<p>Hallo</p>", type = null)
            answers["/menu.pdf"] = html("%PDF-1.7", type = "application/pdf")

            assertEquals("<p>Hallo</p>", pages.page(link("/plain"))?.bytes?.decodeToString())
            assertNull(pages.page(link("/menu.pdf")))
            assertNull(pages.page(link("/gone")))
        }

    @Test
    fun `a page larger than any recipe's is not loaded whole, and not read`() =
        runBlocking {
            answers["/huge"] = html("<p>" + "x".repeat(HUGE_PAGE) + "</p>")

            assertNull(pages.page(link("/huge")))
        }

    @Test
    fun `only web addresses are asked for`() =
        runBlocking {
            listOf("ftp://example.com/recipe", "javascript:alert(1)", "file:///etc/hosts", "Omas Kuchen").forEach { address ->
                assertNull(address, pages.page(address))
                assertNull(address, pages.photo(address))
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun `a photo is loaded as it is, anything else is no photo`() =
        runBlocking {
            answers["/photo.jpg"] =
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "image/jpeg")
                    .body(Buffer().write(byteArrayOf(1, 2, 3)))
                    .build()
            answers["/page.html"] = html("<html></html>")

            assertArrayEquals(byteArrayOf(1, 2, 3), pages.photo(link("/photo.jpg")))
            assertNull(pages.photo(link("/page.html")))
            assertNull(pages.photo(link("/missing.jpg")))
        }

    @Test
    fun `a page that keeps the import waiting stops loading as soon as the import is cancelled`() =
        runBlocking {
            answers["/slow"] =
                MockResponse
                    .Builder()
                    .headersDelay(SLOW_SECONDS, TimeUnit.SECONDS)
                    .body("<p>spät</p>")
                    .build()

            val stopped =
                withTimeout(STOPPED_WITHIN_MILLIS) {
                    val loading = async(Dispatchers.Default) { pages.page(link("/slow")) }
                    delay(STARTED_MILLIS)
                    loading.cancel()
                    runCatching { loading.await() }.exceptionOrNull()
                }

            assertTrue("$stopped", stopped is CancellationException)
        }

    private companion object {
        const val NOT_FOUND = 404
        const val MOVED = 301
        const val HUGE_PAGE = 5 * 1024 * 1024
        const val SLOW_SECONDS = 30L
        const val STARTED_MILLIS = 300L
        const val STOPPED_WITHIN_MILLIS = 5_000L
    }
}
