package app.aroma.data.local

import app.aroma.core.format.Markdown
import app.aroma.core.format.withoutAccents
import app.aroma.core.model.FoundLine
import java.util.Locale

/**
 * What a recipe says about the words of a [search] that its name leaves out: the line with the most of them, and of
 * several the shortest, so that an ingredient comes before a whole step. Null if the name says it all.
 */
internal fun RecipeSearchEntity.lineWith(search: String): FoundLine? {
    val wanted = RecipeQueries.words(search).map(::nameKey).filter { it !in nameKey }
    if (wanted.isEmpty()) return null
    return body
        .lineSequence()
        // What only stands in the address of a link is not quoted.
        .mapNotNull { line -> line.found(wanted)?.let { line.withoutMarkdown().found(wanted) } }
        .maxWithOrNull(compareBy({ it.words.size }, { -it.text.length }))
        ?.fromFirstWord()
}

/** Each of the [wanted] words once, where it is first said. */
private fun String.found(wanted: List<String>): FoundLine? {
    val plain = plain()
    if (wanted.none { it in plain }) return null
    val said = Word.findAll(this).map { it.range to it.value.plain() }.toList()
    val places = wanted.mapNotNull { key -> said.firstOrNull { (_, word) -> word.startsWith(key) }?.first }
    return if (places.isEmpty()) null else FoundLine(this, places.distinct().sortedBy { it.first })
}

private fun String.plain(): String = lowercase(Locale.ROOT).withoutAccents()

/** Steps and notes may be written with Markdown, which nobody should have to read here. */
private fun String.withoutMarkdown(): String = Markdown.parse(this).text.trim()

/** A long line starts shortly before the first word, so that it is in sight. */
private fun FoundLine.fromFirstWord(): FoundLine {
    val first = words.first().first
    if (first <= BEFORE) return this
    val start = (text.indexOf(' ', startIndex = first - BEFORE) + 1).takeIf { it in 1..first } ?: first
    val moved = LEFT_OUT.length - start
    return FoundLine(LEFT_OUT + text.substring(start), words.map { it.first + moved..it.last + moved })
}

private const val BEFORE = 24
private const val LEFT_OUT = "… "

/** Texts from web pages and PDFs may have the dots of an ä as a sign of their own. */
private val Word = Regex("""[\p{L}\p{N}][\p{L}\p{N}\p{M}]*""")
