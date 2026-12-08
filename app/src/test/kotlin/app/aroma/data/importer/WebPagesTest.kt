package app.aroma.data.importer

import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/** Web fetches for imports: sent as the phone's browser and capped at page or photo size. */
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

    private fun html(body: String, type: String? = "text/html; charset=utf-8") =
        MockResponse
            .Builder()
            .apply { type?.let { addHeader("Content-Type", it) } }
            .body(body)
            .build()

    @Test
    fun `only web addresses are asked for`() =
        runBlocking {
            listOf("ftp://example.com/recipe", "javascript:alert(1)", "file:///etc/hosts", "Omas Kuchen").forEach { address ->
                assertNull(address, pages.page(address))
                assertNull(address, pages.photo(address))
            }
            assertTrue(requests.isEmpty())
        }

    private companion object {
        const val NOT_FOUND = 404
    }
}
