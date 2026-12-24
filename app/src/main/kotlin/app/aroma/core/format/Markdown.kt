package app.aroma.core.format

import app.aroma.core.format.StyledText.Span

data class StyledText(val text: String, val spans: List<Span>) {
    sealed interface Span {
        val start: Int
        val end: Int

        data class Bold(override val start: Int, override val end: Int) : Span

        data class Italic(override val start: Int, override val end: Int) : Span

        data class Link(override val start: Int, override val end: Int, val url: String) : Span
    }
}

/** The Markdown subset recipes use (emphasis, links, headings, bullets); anything else shows as written. */
object Markdown {
    fun parse(markdown: String): StyledText = MarkdownReader().read(markdown)
}

private class MarkdownReader {
    private val text = StringBuilder()
    private val spans = mutableListOf<Span>()

    fun read(markdown: String): StyledText {
        markdown.lines().forEachIndexed { index, line ->
            if (index > 0) text.append('\n')
            val content = line.replace(Heading, "")
            add(content.replace(Bullet, "$1• "), style = if (content == line) null else Span::Bold)
        }
        return StyledText(text.toString(), spans.sortedBy { it.start })
    }

    private fun add(line: String, style: ((Int, Int) -> Span)?) {
        val start = text.length
        var read = 0
        Inline.findAll(line).forEach { match ->
            text.append(line, read, match.range.first)
            read = match.range.last + 1
            val (_, bold, _, italic, name, address) = match.destructured
            when {
                bold.isNotEmpty() -> add(bold, Span::Bold)
                italic.isNotEmpty() -> add(italic, Span::Italic)
                match.value.startsWith('[') -> addLink(name, address)
                else -> addLink(match.value, match.value)
            }
        }
        text.append(line, read, line.length)
        if (style != null && text.length > start) spans += style(start, text.length)
    }

    /** Recipes come from strangers too, so only links to web pages open, never one to a file or another app. */
    private fun addLink(name: String, address: String) {
        val start = text.length
        text.append(name)
        address.webLinkOrNull()?.let { spans += Span.Link(start, text.length, it) }
    }

    private companion object {
        val Heading = Regex("""^\s{0,3}#{1,6}\s+""")
        val Bullet = Regex("""^(\s*)[-*+]\s+""")

        const val BOLD = """(\*\*|__)(?!\1)(.+?)\1"""
        const val ITALIC = """(?<![\p{L}\p{Nd}])([*_])(?!\3|[\s\p{Z}])([^*_]*(?:[*_][^*_]*){0,99}?)(?<![\s\p{Z}])\3(?![\p{L}\p{Nd}])"""
        const val NAMED_LINK = """\[([^\[\]]*(?:\[[^\[\]]*][^\[\]]*){0,99})]\(([^()]*(?:\([^()]*\)[^()]*){0,99})\)"""
        val Inline = Regex("$BOLD|$ITALIC|$NAMED_LINK|$WEB_ADDRESS", RegexOption.IGNORE_CASE)
    }
}
