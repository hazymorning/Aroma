package app.aroma.data.importer

import app.aroma.data.await
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit

/** A web page as it was loaded: its bytes, the [charset] its server named, if any, and the [address] it ended up at. */
class WebPage(val bytes: ByteArray, val charset: Charset?, val address: String)

/**
 * Loads what an import reads from the web, as the phone's browser ([userAgent]) asks for it: a recipe's
 * page and photo. Only web addresses, at most so much of each and within so long: what comes from
 * the web is not trusted, and nothing of a page runs.
 */
class WebPages(client: OkHttpClient, private val userAgent: () -> String) {
    private val http = client.newBuilder().callTimeout(READ_SECONDS, TimeUnit.SECONDS).build()

    /** The page at [url]; null where it cannot be loaded, is too large, or is no page. */
    suspend fun page(url: String): WebPage? {
        val address = web(url) ?: return null
        return try {
            http.newCall(request(address)).await { response ->
                val type = response.body.contentType()
                val isPage = type == null || type.subtype == "html" || type.subtype == "xhtml+xml"
                if (!response.isSuccessful || !isPage) return@await null
                val source = response.body.source()
                if (source.request(MAX_PAGE_BYTES + 1)) return@await null
                WebPage(source.buffer.readByteArray(), type?.charset(), response.request.url.toString())
            }
        } catch (_: IOException) {
            null
        }
    }

    /** The photo at [url]; null where it cannot be loaded, is too large, or is no picture. */
    suspend fun photo(url: String): ByteArray? {
        val address = web(url) ?: return null
        return try {
            http.newCall(request(address)).await { response ->
                if (!response.isSuccessful || response.body.contentType()?.type != "image") return@await null
                val source = response.body.source()
                // A photo larger than this is no recipe's photo, and would not fit in memory either.
                if (source.request(MAX_PHOTO_BYTES + 1)) return@await null
                source.buffer.readByteArray()
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun web(url: String): HttpUrl? = url.trim().toHttpUrlOrNull()

    private fun request(address: HttpUrl): Request =
        Request
            .Builder()
            .url(address)
            // A device name outside ASCII would make the header invalid.
            .header("User-Agent", userAgent().filter { it in ' '..'~' })
            .header("Accept-Language", Locale.getDefault().toLanguageTag())
            .build()

    private companion object {
        const val READ_SECONDS = 20L
        const val MAX_PAGE_BYTES = 5L * 1024 * 1024
        const val MAX_PHOTO_BYTES = 16L * 1024 * 1024
    }
}
