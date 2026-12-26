package app.aroma.data.importer

import app.aroma.core.format.IngredientLines
import app.aroma.core.format.SERVINGS
import app.aroma.core.format.TimeText
import app.aroma.core.format.onOneLine
import app.aroma.core.format.toNumberOrNull
import app.aroma.core.format.withoutPictographs
import java.text.Normalizer

/** Finds the parts of a recipe written as plain text, such as the caption of a post or a shared text. */
internal object SocialCaption {
    private val Quoted = Regex("""^[^\n]{0,200}?:\s*["“„«](.*)["”“»]\s*\.?\s*$""", RegexOption.DOT_MATCHES_ALL)
    private val SiteSuffix = Regex("""\s+[|·•–-]\s+(Instagram|TikTok|Facebook|YouTube|Pinterest|Threads)\s*$""", RegexOption.IGNORE_CASE)
    private val PlatformOnly = Regex("""(?:Instagram|TikTok|Facebook|Threads)(?:\s*[|·•–-]\s*Make Your Day)?""", RegexOption.IGNORE_CASE)
    private val SignIn = Regex("""\b(?:log\s?in|sign\s?(?:in|up)|anmelden|einloggen|registrieren)\b""", RegexOption.IGNORE_CASE)

    fun parse(caption: String): CaptionRecipe = CaptionParser(caption).parse()

    /** Link previews quote the caption, as in `Name on Instagram: "…"`. Of the two texts, the one holding more of it counts. */
    fun fromPreview(title: String, description: String): String? =
        if (isSignInPage(title, description)) null else listOf(title, description).map(::unquoted).maxBy { it.length }.ifEmpty { null }

    /** Platforms show blocked visitors a sign-in page, titled just "Instagram" or "Login • Instagram". */
    private fun isSignInPage(title: String, description: String): Boolean {
        if (listOf(title, description).any { Quoted.containsMatchIn(it.trim()) }) return false
        return PlatformOnly.matches(title.trim()) || SignIn.containsMatchIn(title)
    }

    private fun unquoted(text: String): String {
        val trimmed = text.trim().replace(SiteSuffix, "")
        return (Quoted.find(trimmed)?.groupValues?.get(1) ?: trimmed).trim()
    }
}

/**
 * Ingredients and steps starting with "# " are section titles, as in the editor.
 * [name] is empty without a title line, and [source] is the link the text names as its origin.
 */
internal class CaptionRecipe(
    val name: String,
    val description: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val notes: List<String>,
    val servings: Double?,
    val facts: CaptionFacts?,
    val source: String?,
)

/** What Aroma's own shares say on the line under the name: "4 Portionen · ca. 12 Stück · Vorbereitung 10 Min.". */
internal class CaptionFacts(
    val servings: Double?,
    val yieldText: String?,
    val prepTime: String?,
    val cookTime: String?,
    val totalTime: String?,
)

private class CaptionParser(caption: String) {
    private enum class Part { Intro, Ingredients, Steps, Notes }

    private val lines = caption.lines().map(::normalized)
    private val intro = mutableListOf<String>()
    private val ingredients = mutableListOf<String>()
    private val steps = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private val outro = mutableListOf<String>()
    private var part = Part.Intro
    private var numberedSteps = false
    private var inStep = false
    private var servings: Double? = null
    private var facts: CaptionFacts? = null
    private var source: String? = null

    fun parse(): CaptionRecipe {
        lines.forEach(::read)
        val (name, restOfTitle) = title()
        val description = listOfNotNull(restOfTitle) + intro.drop(1) + outro.filterNot(CallToAction::containsMatchIn)
        return CaptionRecipe(
            name = name,
            description = description.joinToString("\n").trim(),
            ingredients = withoutEmptySections(ingredients),
            steps = withoutEmptySections(steps),
            notes = notes.filter { it.isNotBlank() },
            servings = servings ?: lines.firstNotNullOfOrNull(::servingsIn),
            facts = facts,
            source = source,
        )
    }

    /** Numbers, bullets and tips are looked for in the [line] with its emoji, since some bullets are emoji ("▪️"). */
    private fun read(line: String) {
        val text = line.withoutPictographs()
        if (readSource(text) || readFacts(text)) return
        val continuesStep = inStep
        inStep = false
        if (text.isEmpty() || readHeader(line, text)) return
        val note = InlineNote.find(line)?.groupValues?.get(1)
        val numbered = Numbered.find(line)?.groupValues?.get(1)
        when {
            note != null -> notes += note.withoutPictographs()
            numbered != null && part != Part.Notes -> addNumbered(numbered)
            else -> add(line, text, continuesStep)
        }
    }

    private fun readSource(text: String): Boolean {
        if (source != null) return false
        source = SourceLine.matchEntire(text)?.groupValues?.get(1) ?: return false
        return true
    }

    private fun readFacts(text: String): Boolean {
        if (part != Part.Intro || intro.size != 1 || facts != null || ingredients.isNotEmpty()) return false
        facts = factsOf(text) ?: return false
        servings = facts?.servings
        return true
    }

    private fun readHeader(line: String, text: String): Boolean {
        part = headerOf(text) ?: return false
        servings = servings ?: servingsIn(line)
        return true
    }

    private fun addNumbered(step: String) {
        part = Part.Steps
        numberedSteps = true
        addStep(withoutLeadingSymbols(step))
    }

    private fun addStep(step: String) {
        steps += step
        inStep = true
    }

    /** After numbered steps, only a line right below one belongs to it; the rest is text behind the recipe. */
    private fun add(line: String, text: String, continuesStep: Boolean) {
        val bullet = Bullet.find(line)?.groupValues?.get(1)
        val entry = withoutLeadingSymbols(bullet ?: line)
        val title = if (bullet == null && isSectionTitle(text)) IngredientLines.SECTION_PREFIX + undecorated(text) else null
        when {
            part == Part.Ingredients -> ingredients += title ?: entry
            part == Part.Notes -> notes += entry
            part == Part.Steps && title != null && !continuesStep -> steps += title
            part == Part.Steps && !numberedSteps -> addStep(entry)
            part == Part.Steps && continuesStep -> addStep("${steps.removeAt(steps.lastIndex)} $text")
            part == Part.Intro && bullet != null -> ingredients += entry
            part == Part.Intro && ingredients.isEmpty() -> intro += text
            else -> outro += text
        }
    }

    /** The line counts only if it holds nothing but servings, a yield and times, at least one of them readable. */
    private fun factsOf(line: String): CaptionFacts? {
        val parts = line.split(FactSeparator)
        val times = TimeLabels.map { label -> parts.mapNotNull { label.matchEntire(it)?.groupValues?.get(1) }.lastOrNull() }
        val servings = parts.firstOrNull(ServingsOnly::matches)
        val yields = parts.filter { part -> TimeLabels.none { it.matches(part) } } - servings
        if (yields.size > 1 || (servings == null && times.filterNotNull().none { TimeText.read(it) != null })) return null
        val (prep, cook, total) = times
        return CaptionFacts(servings?.let(::servingsIn), yields.firstOrNull(), prep, cook, total)
    }

    /** The intro's first line, cut after its first sentence if long; the rest goes to the description. */
    private fun title(): Pair<String, String?> {
        val clean = undecorated(intro.firstOrNull() ?: return "" to null)
        if (clean.length <= SHORT_TITLE) return clean to null
        val end = SentenceEnd.find(clean)?.takeIf { it.range.first in MIN_TITLE..MAX_SENTENCE }
        if (end != null) return clean.substring(0, end.range.first).trim() to clean.substring(end.range.last + 1).trim().ifEmpty { null }
        // A long name without a sentence end stays whole, only paragraphs are cut.
        if (clean.length <= MAX_TITLE) return clean to null
        val words = clean.take(MAX_TITLE).substringBeforeLast(' ')
        return words to clean.removePrefix(words).trim().ifEmpty { null }
    }

    private fun headerOf(line: String): Part? {
        val text = undecorated(line.replace(Parenthesized, "")).lowercase()
        val isFirst = part == Part.Intro && intro.isEmpty() && ingredients.isEmpty()
        return when {
            line.length > MAX_HEADER -> null
            isFirst && !line.endsWith(":") && TitleStart.containsMatchIn(text) -> null
            IngredientHeader.containsMatchIn(text) -> Part.Ingredients
            StepHeader.containsMatchIn(text) -> Part.Steps
            NoteHeader.containsMatchIn(text) -> Part.Notes
            else -> null
        }
    }

    /** A short line ending in a colon that is no amount, unlike "2 EL Öl:". */
    private fun isSectionTitle(line: String): Boolean = line.endsWith(":") && line.length <= MAX_HEADER && !line.first().isDigit()

    /** A section title at the end has nothing under it. */
    private fun withoutEmptySections(lines: List<String>) =
        lines.filter { it.isNotBlank() }.dropLastWhile { it.startsWith(IngredientLines.SECTION_PREFIX) }

    private companion object {
        const val MIN_TITLE = 8
        const val SHORT_TITLE = 50
        const val MAX_TITLE = 100
        const val MAX_SENTENCE = 90
        const val MAX_HEADER = 48

        val IngredientHeader = Regex("""^(?:zutaten|einkaufsliste|du brauchst|ihr braucht|ingredient|you need|you['’]ll need)""")
        val StepHeader =
            Regex("""^(?:zubereitung|anleitung|schritte|so geht|so wird|instructions|directions|method|steps|preparation|how to make)""")
        val NoteHeader = Regex("""^(?:tipps?|hinweise?|notiz|notizen|tips?|notes?)(?: |$)""")

        /** These head a part of the recipe, as in "Du brauchst für 4 Personen", but also begin names such as "So geht Feierabendküche!". */
        val TitleStart = Regex("""^(?:so geht|so wird|du brauchst|ihr braucht|how to make|you need|you['’]ll need) (?!für |for )""")
        val CallToAction =
            Regex(
                "speicher|folg|teilt|markier|kommentier|save th(?:is|e)|follow|share|link in|tag a|comment",
                RegexOption.IGNORE_CASE,
            )

        val Numbered = Regex("""^(?:(?:schritt|step)\s*)?\d{1,2}\s*[.):]\s+(.+)$""", RegexOption.IGNORE_CASE)
        val Bullet = Regex("""^[-–—•·*▪▫◦●○✓✔➤►▶→]\s*(.+)$""")
        val InlineNote = Regex("""^\W*(?:tipp|tip|hinweis|note)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        val SourceLine = Regex("""(?:quelle|source|original|rezept von|recipe from)\s*:\s*(https?://\S+)""", RegexOption.IGNORE_CASE)
        val SentenceEnd = Regex("""[.!?]\s|\s[–—-]\s|\s\|\s""")
        val Parenthesized = Regex("""\(.*?\)""")

        val FactSeparator = Regex("""\s+·\s+""")
        val TimeLabels =
            listOf(
                "vorbereitung|vorbereitungszeit|arbeitszeit|prep|preparation",
                "kochzeit|koch-/backzeit|backzeit|garzeit|cooking|cook time|baking|bake time",
                "gesamt|gesamtzeit|total|ready in",
            ).map { names -> Regex("""(?:$names)(?: time)?\s*:?\s+(.+)""", RegexOption.IGNORE_CASE) }
        val ServingsOnly = Regex("""\d+(?:[.,]\d+)?\s*(?:$SERVINGS)""", RegexOption.IGNORE_CASE)
        val Servings = Regex("""(\d+(?:[.,]\d+)?)\s*(?:$SERVINGS)\b|serves\s+(\d+)""", RegexOption.IGNORE_CASE)

        fun servingsIn(line: String): Double? = Servings.find(line)?.run { groupValues[1].ifEmpty { groupValues[2] } }?.toNumberOrNull()

        val Bold = Regex("""[\x{1D400}-\x{1D7FF}]+""")
        val Keycap = Regex("(\\d)\uFE0F?\u20E3")
        val OnlyTags = Regex("""(?:[#@][\p{L}\p{N}_.]+\s*){1,99}""")
        val TrailingTags = Regex("""(?:\s+#[\p{L}\p{N}_]+){1,99}\s*$""")
        val InlineTag = Regex("""#([\p{L}\p{N}_]+)""")

        /**
         * Turns letters and digits in bold ("𝗭𝘂𝘁𝗮𝘁𝗲𝗻") into plain ones and keycap digits ("1️⃣") into "1.". Drops trailing
         * hashtags, keeping the word of inline ones.
         */
        fun normalized(line: String): String {
            val plain = line.replace(Bold) { Normalizer.normalize(it.value, Normalizer.Form.NFKC) }
            val text = plain.replace(Keycap, "$1.").trim()
            return if (OnlyTags.matches(text)) "" else text.replace(TrailingTags, "").replace(InlineTag, "$1").trim()
        }

        /** Decorative symbols that are no emoji, such as "✦" or "☆", but not "°", which belongs to temperatures. */
        val Symbols = Regex("""[\p{So}&&[^°]]+""")
        val LeadingSymbols = Regex("""^[\s\p{So}&&[^°]]+""")

        fun withoutLeadingSymbols(text: String): String = text.withoutPictographs().replace(LeadingSymbols, "").trim()

        fun undecorated(text: String): String =
            text
                .withoutPictographs()
                .replace(Symbols, "")
                .onOneLine()
                .trim('-', '–', '—', '|', ':', '·', '*', '_', ' ')
    }
}
