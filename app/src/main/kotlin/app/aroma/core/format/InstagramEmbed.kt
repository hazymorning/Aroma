package app.aroma.core.format

/**
 * Reads a post from its embed page (".../p/{code}/embed/captioned/"), which has the caption and photo in its HTML.
 * Browsers get a page that loads them by script instead, so the request must not look like a browser's.
 */
object InstagramEmbed {
    private val Code = Regex("""/(?:p|reels?|tv)/([A-Za-z0-9_-]+)""")
    private const val CAPTION = """<div class="Caption">"""
    private const val COMMENTS = """<div class="CaptionComments">"""
    private val Author = Regex("""<a class="CaptionUsername"[^>]*>.*?</a>""", RegexOption.DOT_MATCHES_ALL)
    private val LineBreak = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val Tag = Regex("""<[^>]+>""")
    private val Blank = Regex("""\n{3,}""")
    private val Photo = Regex("""<img\b[^>]*\bclass="EmbeddedMediaImage"[^>]*>""")
    private val Source = Regex("""\bsrc="([^"]+)"""")

    /** From "/reel/{code}/" or "/{user}/p/{code}/"; null for "/share/" links, which name no post until followed. */
    fun code(path: String): String? = if (path.startsWith("/share/")) null else Code.find(path)?.groupValues?.get(1)

    /** Keeps line breaks and drops the author's name. */
    fun caption(html: String): String? {
        val start = html.indexOf(CAPTION).takeIf { it >= 0 } ?: return null
        val body = html.substring(start + CAPTION.length)
        val end = listOf(body.indexOf(COMMENTS), body.indexOf("</div>")).filter { it >= 0 }.minOrNull() ?: body.length
        val text =
            LinkPreview.decode(
                body
                    .substring(0, end)
                    .replace(Author, "")
                    .replace(LineBreak, "\n")
                    .replace(Tag, ""),
            )
        return text
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Blank, "\n\n")
            .trim()
            .ifEmpty { null }
    }

    fun photo(html: String): String? =
        Photo
            .find(html)
            ?.let { Source.find(it.value) }
            ?.groupValues
            ?.get(1)
            ?.let(LinkPreview::decode)
}
