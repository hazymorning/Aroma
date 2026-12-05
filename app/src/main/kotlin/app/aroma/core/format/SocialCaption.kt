package app.aroma.core.format

/**
 * Recipe text as people write it down: the caption of a social media post, a recipe pasted or shared
 * from another app, or one Aroma shared itself. A post's link preview, which for Instagram and similar
 * sites holds the whole caption, frames it in the platform's words: `Name on Instagram: "…"`. This
 * recovers the caption and splits any such text into the parts of a recipe.
 */
object SocialCaption {
    // Mealie numbers a name it already has, so a post it imported twice ends in " (1)" after the quote.
    private val Quoted = Regex("""^[^\n]{0,200}?:\s*["“„«](.*)["”“»]\s*\.?(\s+\(\d+\))?\s*$""", RegexOption.DOT_MATCHES_ALL)
    private val SiteSuffix = Regex("""\s+[|·•–-]\s+(Instagram|TikTok|Facebook|YouTube|Pinterest|Threads)\s*$""", RegexOption.IGNORE_CASE)

    /** The post's own text from a link preview's title and description, whichever holds more of it. */
    fun extract(title: String, description: String): String =
        listOf(title, description)
            .map(::unwrap)
            .maxBy { it.length }

    /**
     * Whether a link preview shows the platform's sign-in page, which it shows visitors it does not
     * let in, rather than a post: no text framed as a post's, and a title that names only the
     * platform or the signing in ("Instagram", "Login • Instagram").
     */
    fun isSignInPage(title: String, description: String): Boolean {
        if (listOf(title, description).any { Quoted.containsMatchIn(it.trim()) }) return false
        val name = title.trim().replace(Numbered, "")
        return PlatformOnly.matches(name) || SignIn.containsMatchIn(name)
    }

    private val Numbered = Regex("""\s+\(\d+\)$""")
    private val PlatformOnly = Regex("""(?:Instagram|TikTok|Facebook|Threads)(?:\s*[|·•–-]\s*Make Your Day)?""", RegexOption.IGNORE_CASE)
    private val SignIn = Regex("""\b(?:log\s?in|sign\s?(?:in|up)|anmelden|einloggen|registrieren)\b""", RegexOption.IGNORE_CASE)

    private fun unwrap(text: String): String {
        val trimmed = text.trim().replace(SiteSuffix, "")
        return (Quoted.find(trimmed)?.groupValues?.get(1) ?: trimmed).trim()
    }

    fun parse(caption: String): CaptionRecipe = CaptionParser(caption).parse()
}

/**
 * A recipe read out of free text, without its emoji. Ingredient lines starting with "# " are section
 * titles, as in the editor, and so are such steps the titles of the steps after them. [name] is empty
 * when the text does not start with anything that reads as a title. The times are as written, the
 * [source] is the link the text names as its origin.
 */
data class CaptionRecipe(
    val name: String,
    val description: String,
    val ingredients: List<String>,
    val steps: List<String>,
    val notes: List<String>,
    val servings: Double?,
    val yieldText: String? = null,
    val prepTime: String? = null,
    val cookTime: String? = null,
    val totalTime: String? = null,
    val source: String? = null,
) {
    /** Whether the text holds a whole recipe: ingredients and the steps to make it. */
    val isRecipe: Boolean get() = ingredients.isNotEmpty() && steps.isNotEmpty()
}

private class CaptionParser(caption: String) {
    private enum class Part { Intro, Ingredients, Steps, Notes }

    private val lines = caption.replace("\r\n", "\n").lines().map(::normalize)
    private val intro = mutableListOf<String>()
    private val ingredients = mutableListOf<String>()
    private val steps = mutableListOf<String>()
    private val notes = mutableListOf<String>()
    private val outro = mutableListOf<String>()

    fun parse(): CaptionRecipe {
        var part = Part.Intro
        var numberedSteps = false
        var continuesStep = false
        var servings: Double? = null
        var facts: Facts? = null
        var source: String? = null
        for (line in lines) {
            // Numbers, bullets and tips are read from the line as written, as some bullets are emoji ("▪️").
            // Everything else leaves the emoji out, and a line of only emoji ends a step as an empty one does.
            val text = line.withoutPictographs()
            if (text.isEmpty()) {
                continuesStep = false
                continue
            }
            val link = SourceLine.matchEntire(text)?.groupValues?.get(1)
            if (link != null && source == null) {
                source = link
                continue
            }
            // What the recipe makes and how long it takes, on the line under its name, as Aroma shares it.
            if (part == Part.Intro && intro.size == 1 && facts == null && ingredients.isEmpty()) {
                facts = factsOf(text)
                if (facts != null) continue
            }
            val header = headerOf(text)
            if (header != null) {
                part = header
                servings = servings ?: servingsIn(line)
                continuesStep = false
                continue
            }
            val numbered = Numbered.find(line)?.groupValues?.get(1)
            val bullet = Bullet.find(line)?.groupValues?.get(1)
            val inlineNote = InlineNote.find(line)?.groupValues?.get(1)
            var addsToStep = false
            when {
                inlineNote != null -> {
                    notes += inlineNote.withoutPictographs()
                }

                numbered != null && part != Part.Notes -> {
                    part = Part.Steps
                    numberedSteps = true
                    steps += withoutLeadingSymbols(numbered)
                    addsToStep = true
                }

                // A title over the steps that follow, set apart from the step before it.
                part == Part.Steps && !continuesStep && isSubHeader(text, bullet) -> {
                    steps += "# " + plain(text)
                }

                part == Part.Steps && numberedSteps && continuesStep -> {
                    steps[steps.lastIndex] = steps.last() + " " + text
                    addsToStep = true
                }

                part == Part.Steps && numberedSteps -> {
                    outro += text
                }

                part == Part.Steps -> {
                    steps += withoutLeadingSymbols(bullet ?: line)
                    addsToStep = true
                }

                part == Part.Ingredients -> {
                    ingredients += if (isSubHeader(text, bullet)) "# " + plain(text) else withoutLeadingSymbols(bullet ?: line)
                }

                part == Part.Notes -> {
                    notes += withoutLeadingSymbols(bullet ?: line)
                }

                bullet != null -> {
                    ingredients += withoutLeadingSymbols(bullet)
                }

                ingredients.isEmpty() && steps.isEmpty() -> {
                    intro += text
                }

                else -> {
                    outro += text
                }
            }
            continuesStep = addsToStep
        }
        val (name, titleRest) = title()
        val description = listOfNotNull(titleRest) + intro.drop(1) + outro.filterNot(::isCallToAction)
        return CaptionRecipe(
            name = name,
            description = description.joinToString("\n").trim(),
            ingredients = ingredients.filter { it.isNotBlank() }.dropLastWhile { it.startsWith("# ") },
            steps = steps.filter { it.isNotBlank() }.dropLastWhile { it.startsWith("# ") },
            notes = notes.filter { it.isNotBlank() },
            servings = facts?.servings ?: servings ?: lines.firstNotNullOfOrNull(::servingsIn),
            yieldText = facts?.yieldText,
            prepTime = facts?.prepTime,
            cookTime = facts?.cookTime,
            totalTime = facts?.totalTime,
            source = source,
        )
    }

    /** What a recipe makes and how long it takes, as a line of facts tells it. */
    private class Facts(
        val servings: Double?,
        val yieldText: String?,
        val prepTime: String?,
        val cookTime: String?,
        val totalTime: String?,
    )

    /**
     * [line] as a line of facts, "4 Portionen · Vorbereitung 10 Min. · Gesamt 30 Min.": parts set apart
     * by a middle dot, each a yield or a time by its name, at least one of them a time or servings;
     * null for any other line.
     */
    private fun factsOf(line: String): Facts? {
        val parts = line.split(FactSeparator).map { it.trim() }.filter { it.isNotEmpty() }
        var servings: Double? = null
        var yieldText: String? = null
        val times = mutableMapOf<TimeKind, String>()
        for (part in parts) {
            val time =
                TimeLabels.firstNotNullOfOrNull { (kind, label) ->
                    label.matchEntire(part)?.let { kind to it.groupValues[1].trim() }
                }
            when {
                time != null -> times[time.first] = time.second
                servings == null && ServingsOnly.matches(part) -> servings = servingsIn(part)
                yieldText == null -> yieldText = part
                else -> return null
            }
        }
        // A line that only looks like one, "Total lecker · schnell", names no servings and no time to read.
        if (servings == null && times.values.none { TimeText.read(it) != null }) return null
        return Facts(servings, yieldText, times[TimeKind.Prep], times[TimeKind.Cook], times[TimeKind.Total])
    }

    private enum class TimeKind { Prep, Cook, Total }

    /** First line of the intro, cut after its first sentence when it runs long. */
    private fun title(): Pair<String, String?> {
        val clean = plain(intro.firstOrNull() ?: return "" to null)
        if (clean.length <= SHORT_TITLE) return clean to null
        val end = SentenceEnd.find(clean)?.takeIf { it.range.first in MIN_TITLE..MAX_SENTENCE }
        if (end != null) return clean.substring(0, end.range.first).trim() to clean.substring(end.range.last + 1).trim().ifEmpty { null }
        // A long name without a sentence in it stays whole; only a paragraph is cut.
        if (clean.length <= MAX_TITLE) return clean to null
        val words = clean.take(MAX_TITLE).substringBeforeLast(' ')
        return words to clean.removePrefix(words).trim().ifEmpty { null }
    }

    private fun headerOf(line: String): Part? {
        val text =
            plain(line)
                .replace(Parenthesized, "")
                .trimEnd(':')
                .trim()
                .lowercase()
        if (text.isEmpty() || line.length > MAX_HEADER) return null
        return when {
            IngredientHeaders.any { text.startsWith(it) } -> Part.Ingredients
            StepHeaders.any { text.startsWith(it) } -> Part.Steps
            NoteHeaders.any { text == it || text.startsWith("$it ") } -> Part.Notes
            else -> null
        }
    }

    /** A title over the lines that follow: short, ending in a colon, and not an amount, as "2 EL Öl:" is. */
    private fun isSubHeader(line: String, bullet: String?): Boolean =
        bullet == null && line.endsWith(":") && line.length <= MAX_HEADER && !line.first().isDigit()

    private fun servingsIn(line: String): Double? =
        Servings
            .find(line)
            ?.groupValues
            ?.drop(1)
            ?.firstOrNull { it.isNotEmpty() }
            ?.replace(',', '.')
            ?.toDoubleOrNull()

    private fun isCallToAction(line: String): Boolean = line.lowercase().let { text -> CallsToAction.any { it in text } }

    companion object {
        private const val MIN_TITLE = 8
        private const val SHORT_TITLE = 50
        private const val MAX_TITLE = 100
        private const val MAX_SENTENCE = 90
        private const val MAX_HEADER = 48

        private val Numbered = Regex("""^(?:(?:schritt|step)\s*)?\d{1,2}\s*[.):]\s+(.+)$""", RegexOption.IGNORE_CASE)
        private val SourceLine =
            Regex("""^(?:quelle|source|original|rezept von|recipe from)\s*:\s*(https?://\S+)$""", RegexOption.IGNORE_CASE)
        private val FactSeparator = Regex("""\s+·\s+""")
        private val ServingsOnly =
            Regex("""^\d+(?:[.,]\d+)?\s*(?:portionen|portion|personen|person|servings|serving|people|persons)$""", RegexOption.IGNORE_CASE)

        /** The names of the times a line of facts gives, in German and English, each before the time it names. */
        private val TimeLabels =
            listOf(
                TimeKind.Prep to "vorbereitung|vorbereitungszeit|arbeitszeit|prep|prep time|preparation",
                TimeKind.Cook to "kochzeit|koch-/backzeit|backzeit|garzeit|cooking|cook time|baking|bake time",
                TimeKind.Total to "gesamt|gesamtzeit|total|total time|ready in",
            ).map { (kind, names) -> kind to Regex("""^(?:$names)\s*:?\s+(.+)$""", RegexOption.IGNORE_CASE) }
        private val Bullet = Regex("""^[-–—•·*▪▫◦●○✓✔➤►▶→]\s*(.+)$""")
        private val InlineNote = Regex("""^\W*(?:tipp|tip|hinweis|note)\s*:\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val SentenceEnd = Regex("""[.!?]\s|\s[–—-]\s|\s\|\s""")
        private val Parenthesized = Regex("""\(.*?\)""")
        private val Servings =
            Regex(
                """(\d+(?:[.,]\d+)?)\s*(?:portionen|portion|personen|person|servings|serving|people|persons)\b|serves\s+(\d+)""",
                RegexOption.IGNORE_CASE,
            )
        private val Keycap = Regex("""(\d)️?⃣""")
        private val OnlyTags = Regex("""^(?:[#@][\p{L}\p{N}_.]+\s*)+$""")
        private val TrailingTags = Regex("""(?:\s+#[\p{L}\p{N}_]+)+\s*$""")
        private val InlineTag = Regex("""#([\p{L}\p{N}_]+)""")

        private val IngredientHeaders =
            listOf(
                "zutaten",
                "ingredients",
                "ingredient",
                "einkaufsliste",
                "du brauchst",
                "ihr braucht",
                "you need",
                "you’ll need",
                "you'll need",
            )
        private val StepHeaders =
            listOf(
                "zubereitung",
                "anleitung",
                "so geht",
                "so wird",
                "schritte",
                "instructions",
                "directions",
                "method",
                "steps",
                "how to make",
                "preparation",
            )
        private val NoteHeaders = listOf("tipp", "tipps", "tip", "tips", "hinweis", "hinweise", "notiz", "notizen", "notes", "note")
        private val CallsToAction =
            listOf(
                "speicher",
                "save this",
                "save the",
                "folg",
                "follow",
                "link in",
                "teilt",
                "share",
                "markier",
                "tag a",
                "kommentier",
                "comment",
            )

        /** Keycap digits ("1️⃣") become plain numbering; hashtags at the end of a line go, inline ones keep their word. */
        private fun normalize(line: String): String {
            val text = line.replace(Keycap, "$1.").trim()
            if (OnlyTags.matches(text)) return ""
            return text.replace(TrailingTags, "").replace(InlineTag, "$1").trim()
        }

        /** Symbols that are not emoji, such as "✦" or "☆", still decorate a line or lead it as bullets do; "°" is a temperature's. */
        private fun isSymbol(codePoint: Int): Boolean =
            Character.getType(codePoint) == Character.OTHER_SYMBOL.toInt() && codePoint != DEGREE

        /** [text] without emoji or the symbols that lead it. */
        private fun withoutLeadingSymbols(text: String): String {
            val clean = text.withoutPictographs()
            var index = 0
            while (index < clean.length) {
                val codePoint = clean.codePointAt(index)
                if (!isSymbol(codePoint) && !Character.isWhitespace(codePoint)) break
                index += Character.charCount(codePoint)
            }
            return clean.substring(index).trim()
        }

        /** Text without emoji or symbols, for names and headers. */
        fun plain(text: String): String =
            buildString { text.withoutPictographs().codePoints().forEach { if (!isSymbol(it)) appendCodePoint(it) } }
                .replace(Regex("""\s+"""), " ")
                .trim()
                .trim('-', '–', '—', '|', ':', '·', '*', '_', ' ')

        private const val DEGREE = 0x00B0
    }
}
