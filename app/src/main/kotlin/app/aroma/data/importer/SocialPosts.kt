package app.aroma.data.importer

import app.aroma.core.format.onTidyLines
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

data class SocialPost(val caption: String, val image: String?)

/** Reads posts without a sign-in: on Instagram from the page made for showing a post elsewhere, otherwise from the link preview. */
class SocialPosts(client: OkHttpClient, private val appAgent: String, private val userAgent: () -> String) {
    private val web = WebPages(client, READ_SECONDS, userAgent)

    /** Null where the platform asks for a sign-in. */
    suspend fun read(url: String): SocialPost? {
        val address = url.trim().toHttpUrlOrNull() ?: return null
        return embedded(address) ?: linkPreview(address)
    }

    private suspend fun embedded(address: HttpUrl): SocialPost? {
        if (!address.isAt(INSTAGRAM)) return null
        val code = postCode(address.encodedPath) ?: shared(address)?.let(::postCode) ?: return null
        val embed =
            address
                .newBuilder()
                .encodedPath("/p/$code/embed/captioned/")
                .query(null)
                .fragment(null)
                .build()
        return post(embed, appAgent) { page ->
            caption(page)?.let { SocialPost(it, page.selectFirst("img.EmbeddedMediaImage")?.attr("src")?.ifEmpty { null }) }
        }
    }

    /** From "/reel/{code}/" or "/{user}/p/{code}/". The code in a "/share/" link is not the post's. */
    private fun postCode(path: String): String? = if (path.startsWith("/share/")) null else PostCode.find(path)?.groupValues?.get(1)

    /** A "/share/" link leads to the post, or to a sign-in page that names the post it leads to next. */
    private suspend fun shared(address: HttpUrl): String? {
        if (address.pathSegments.first() != "share") return null
        return web.fetch(address, appAgent) { response ->
            val end = response.request.url
            end.queryParameter("next") ?: end.encodedPath
        }
    }

    /** Without the author's name and the comments. */
    private fun caption(page: Document): String? {
        val caption = page.selectFirst("div.Caption") ?: return null
        caption.select(".CaptionUsername, .CaptionComments").remove()
        return caption.wholeText().onTidyLines().ifEmpty { null }
    }

    private suspend fun linkPreview(address: HttpUrl): SocialPost? =
        post(address, userAgent()) { page ->
            val title = page.meta("og:title", "twitter:title").orEmpty()
            val description = page.meta("og:description", "twitter:description", "description").orEmpty()
            val image = page.meta("og:image:secure_url", "og:image", "twitter:image")
            SocialCaption.fromPreview(title, description)?.let { SocialPost(it, image) }
        }

    private fun Document.meta(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            select("meta[property=$key], meta[name=$key]").map { it.attr("content") }.firstOrNull(String::isNotBlank)
        }

    private suspend fun post(address: HttpUrl, agent: String, read: (Document) -> SocialPost?): SocialPost? {
        val html =
            web.fetch(address, agent) { response ->
                val asksForSignIn = "login" in response.request.url.encodedPath
                if (!response.isSuccessful || asksForSignIn) return@fetch null
                val source = response.body.source()
                source.request(MAX_PAGE_BYTES)
                source.buffer.readUtf8(minOf(source.buffer.size, MAX_PAGE_BYTES))
            } ?: return null
        return withContext(Dispatchers.Default) { read(Jsoup.parse(html)) }
    }

    companion object {
        private const val READ_SECONDS = 15L
        private const val MAX_PAGE_BYTES = 2L * 1024 * 1024
        private const val INSTAGRAM = "instagram.com"

        private val Platforms = listOf(INSTAGRAM, "facebook.com", "fb.watch", "threads.net", "threads.com", "tiktok.com")
        private val PostCode = Regex("""/(?:p|reels?|tv)/([A-Za-z0-9_-]+)""")

        /** Links to platforms whose recipes live only in a caption or video. */
        fun isPost(url: String): Boolean = url.trim().toHttpUrlOrNull()?.let { address -> Platforms.any { address.isAt(it) } } == true

        private fun HttpUrl.isAt(platform: String): Boolean = host == platform || host.endsWith(".$platform")
    }
}
