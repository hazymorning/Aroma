package app.aroma.data.importer

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertNull
import org.junit.Test

class WebPagesTest {
    @Test
    fun `only web addresses are asked for`() =
        runBlocking {
            val pages = WebPages(OkHttpClient()) { "Browser" }
            listOf("ftp://example.com/recipe", "javascript:alert(1)", "file:///etc/hosts", "Omas Kuchen").forEach { address ->
                assertNull(address, pages.page(address))
                assertNull(address, pages.photo(address))
            }
        }
}
