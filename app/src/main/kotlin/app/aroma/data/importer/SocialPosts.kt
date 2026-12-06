package app.aroma.data.importer

import app.aroma.core.format.InstagramEmbed
import app.aroma.core.format.LinkPreview
import app.aroma.core.format.SocialCaption
import app.aroma.data.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class SocialPost(val caption: String, val image: String?)

/**
 * Instagram posts come from their embed, which needs no sign-in; other posts and failed embeds from the
 * link preview as the browser ([userAgent]) sees it. [appAgent] makes the embed serve the caption in its HTML.
 */
class SocialPosts(client: OkHttpClient, private val appAgent: String = "Aroma", private val userAgent: () -> String) {
    private val http =
        client
            .newBuilder()
            .callTimeout(READ_SECONDS, TimeUnit.SECONDS)
            .build()

    /** Null when the platform requires sign-in. */
    suspend fun read(url: String): SocialPost? {
        val address = url.trim().toHttpUrlOrNull() ?: return null
        return embedded(address) ?: linkPreview(address)
    }

    /** The embed answers in about a second with caption and photo in the HTML. */
    private suspend fun embedded(address: HttpUrl): SocialPost? {
        if (address.host != INSTAGRAM && !address.host.endsWith(".$INSTAGRAM")) return null
        val code = InstagramEmbed.code(address.encodedPath) ?: shared(address)?.let(InstagramEmbed::code) ?: return null
        val embed =
            address
                .newBuilder()
                .encodedPath("/p/$code/embed/captioned/")
                .query(null)
                .fragment(null)
                .build()
        val html = page(embed, appAgent) ?: return null
        return withContext(Dispatchers.Default) {
            InstagramEmbed.caption(html)?.let { caption -> SocialPost(caption, InstagramEmbed.photo(html)) }
        }
    }

    /** Resolves instagram.com/share/... links, also via the sign-in page's "next" parameter. */
    private suspend fun shared(address: HttpUrl): String? {
        if (address.pathSegments.firstOrNull() != "share") return null
        return try {
            http.newCall(request(address, appAgent)).await { response ->
                val end = response.request.url
                end.queryParameter("next") ?: end.encodedPath
            }
        } catch (_: IOException) {
            null
        }
    }

    private suspend fun linkPreview(address: HttpUrl): SocialPost? {
        val html = page(address, userAgent()) ?: return null
        val preview = withContext(Dispatchers.Default) { LinkPreview.parse(html) }
        val caption = SocialCaption.extract(preview.title, preview.description)
        if (caption.isBlank() || SocialCaption.isSignInPage(preview.title, preview.description)) return null
        return SocialPost(caption, preview.image)
    }

    /** Null on failure or a redirect to a login page; reads at most [MAX_PAGE_BYTES]. */
    private suspend fun page(address: HttpUrl, agent: String): String? =
        try {
            http.newCall(request(address, agent)).await { response ->
                if (!response.isSuccessful || "login" in response.request.url.encodedPath) return@await null
                val source = response.body.source()
                source.request(MAX_PAGE_BYTES)
                source.buffer.readUtf8(minOf(source.buffer.size, MAX_PAGE_BYTES))
            }
        } catch (_: IOException) {
            null
        }

    private fun request(address: HttpUrl, agent: String): Request =
        Request
            .Builder()
            .url(address)
            // Non-ASCII characters, e.g. from the device name, make the header invalid.
            .header("User-Agent", agent.filter { it in ' '..'~' })
            .header("Accept-Language", Locale.getDefault().toLanguageTag())
            .build()

    companion object {
        private const val READ_SECONDS = 15L

        /** The link preview is in the page's head, so the rest is not needed. */
        private const val MAX_PAGE_BYTES = 2L * 1024 * 1024

        private const val INSTAGRAM = "instagram.com"

        private val Hosts = listOf(INSTAGRAM, "facebook.com", "fb.watch", "threads.net", "threads.com", "tiktok.com")

        /** Links to platforms whose recipes live only in a caption or video. */
        fun isPost(url: String): Boolean {
            val host = url.trim().toHttpUrlOrNull()?.host ?: return false
            return Hosts.any { host == it || host.endsWith(".$it") }
        }
    }
}
