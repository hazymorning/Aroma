package app.aroma.data.importer

import app.aroma.data.await
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit

/** [charset] is the server's, if any; [address] is the final URL after redirects. */
class WebPage(val bytes: ByteArray, val charset: Charset?, val address: String)

/**
 * Fetches recipe pages and photos as the browser ([userAgent]) would. Responses are untrusted, so only
 * http(s) is fetched, with size and time limits, and no page script runs.
 */
class WebPages(client: OkHttpClient, timeoutSeconds: Long = READ_SECONDS, private val userAgent: () -> String) {
    private val http = client.newBuilder().callTimeout(timeoutSeconds, TimeUnit.SECONDS).build()

    /** Null if unreachable, too large or not HTML. */
    suspend fun page(url: String): WebPage? {
        val address = web(url) ?: return null
        return fetch(address) { response ->
            val type = response.body.contentType()
            val isPage = type == null || type.subtype == "html" || type.subtype == "xhtml+xml"
            if (!response.isSuccessful || !isPage) return@fetch null
            val source = response.body.source()
            if (source.request(MAX_PAGE_BYTES + 1)) return@fetch null
            WebPage(source.buffer.readByteArray(), type?.charset(), response.request.url.toString())
        }
    }

    /** Null if unreachable, too large or not an image. */
    suspend fun photo(url: String): ByteArray? {
        val address = web(url) ?: return null
        return fetch(address) { response ->
            if (!response.isSuccessful || response.body.contentType()?.type != "image") return@fetch null
            val source = response.body.source()
            // Anything larger is no recipe photo and risks running out of memory.
            if (source.request(MAX_PHOTO_BYTES + 1)) return@fetch null
            source.buffer.readByteArray()
        }
    }

    /** What [read] takes from the response to [address], asked for as [agent]; null if unreachable. */
    internal suspend fun <T> fetch(address: HttpUrl, agent: String = userAgent(), read: (Response) -> T?): T? =
        try {
            http.newCall(request(address, agent)).await(read)
        } catch (_: IOException) {
            null
        }

    private fun web(url: String): HttpUrl? = url.trim().toHttpUrlOrNull()

    private fun request(address: HttpUrl, agent: String): Request =
        Request
            .Builder()
            .url(address)
            // Non-ASCII characters, e.g. from the device name, make the header invalid.
            .header("User-Agent", agent.filter { it in ' '..'~' })
            .header("Accept-Language", Locale.getDefault().toLanguageTag())
            .build()

    private companion object {
        const val READ_SECONDS = 20L
        const val MAX_PAGE_BYTES = 5L * 1024 * 1024
        const val MAX_PHOTO_BYTES = 16L * 1024 * 1024
    }
}
