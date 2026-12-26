package app.aroma.data.importer

import app.aroma.data.await
import app.aroma.data.bytesUpTo
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit

/** [address] is where the page is after all redirects, which becomes the recipe's source. */
class WebPage(val bytes: ByteArray, val serverCharset: Charset?, val address: String)

/**
 * Loads recipe pages and photos as the phone's browser ([userAgent]) would. What a page sends can't be trusted,
 * so there are limits on its size and time, and none of its scripts run.
 */
class WebPages(client: OkHttpClient, timeoutSeconds: Long = READ_SECONDS, private val userAgent: () -> String) {
    private val http = client.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).build()

    suspend fun page(url: String): WebPage? =
        load(url) { response ->
            val type = response.body.contentType()
            val isPage = type == null || type.subtype == "html" || type.subtype == "xhtml+xml"
            val bytes = if (isPage) response.bytesUpTo(MAX_PAGE_BYTES) else null
            bytes?.let { WebPage(it, type?.charset(), response.request.url.toString()) }
        }

    suspend fun photo(url: String): ByteArray? =
        load(url) { response -> if (response.body.contentType()?.type == "image") response.bytesUpTo(MAX_PHOTO_BYTES) else null }

    private suspend fun <T> load(url: String, read: (Response) -> T?): T? {
        val address = url.trim().toHttpUrlOrNull() ?: return null
        return fetch(address, userAgent()) { response -> if (response.isSuccessful) read(response) else null }
    }

    internal suspend fun <T> fetch(address: HttpUrl, agent: String, read: (Response) -> T?): T? {
        val request =
            Request
                .Builder()
                .url(address)
                .header("User-Agent", agent.filter { it in HeaderLetters })
                .header("Accept-Language", Locale.getDefault().toLanguageTag())
                .build()
        return try {
            http.newCall(request).await(read)
        } catch (_: IOException) {
            null
        }
    }

    private companion object {
        const val READ_SECONDS = 20L
        const val MAX_PAGE_BYTES = 5L * 1024 * 1024
        const val MAX_PHOTO_BYTES = 16L * 1024 * 1024
        val HeaderLetters = ' '..'~'
    }
}
