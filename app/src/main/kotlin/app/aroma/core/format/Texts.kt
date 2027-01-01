package app.aroma.core.format

import java.text.Normalizer
import java.util.Locale

fun String.withoutAccents(): String =
    if (all { it < FIRST_ACCENT }) this else Normalizer.normalize(this, Normalizer.Form.NFKD).replace(Marks, "")

/** As Mealie makes its slugs: "Crème brûlée" is "creme-brulee". */
fun slug(text: String): String =
    text
        .lowercase(Locale.ROOT)
        .replace("ß", "ss")
        .withoutAccents()
        .replace(NotInSlug, "-")
        .trim('-')

fun String.onOneLine(): String = trim().replace(AnySpace, " ")

fun String.onTidyLines(): String = lines().joinToString("\n") { it.onOneLine() }.replace(BlankLines, "\n\n").trim()

/** Links from other apps, websites and backups are only kept if they open a web page. */
fun String.webLinkOrNull(): String? =
    trim().takeIf { it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true) }

fun String.toNumberOrNull(): Double? = replace(',', '.').toDoubleOrNull()

/** "2" rather than "2.0". */
fun Double.plain(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()

internal fun words(list: String): Set<String> = list.trim().split(AnySpace).toSet()

private const val IN_ADDRESS = """[^\s()\[\]<>"“”„«»]"""

/** Brackets and punctuation around the address of a page are not part of it, but the brackets in "…/wiki/Brot_(Begriff)" are. */
internal const val WEB_ADDRESS = """https?://$IN_ADDRESS+(?:[(\[]$IN_ADDRESS*[)\]]$IN_ADDRESS*){0,99}(?<![.,;:!?…'’‘*])"""

/** Each with the one of [before] that reads the same. If two read the same, each gets its own. */
internal fun <T> List<T>.pairedWith(before: List<T>, reading: (T) -> Any?): List<Pair<T, T?>> {
    val left = before.groupBy(reading).mapValues { it.value.toMutableList() }
    return map { it to left[reading(it)]?.removeFirstOrNull() }
}

internal val AnySpace = Regex("""[\s\p{Z}]+""")
private val BlankLines = Regex("""\n{3,}""")
private const val FIRST_ACCENT = '\u0080'
private val Marks = Regex("""\p{Mn}+""")
private val NotInSlug = Regex("""[^a-z0-9]+""")
