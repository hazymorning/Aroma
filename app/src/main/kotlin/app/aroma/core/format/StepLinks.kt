package app.aroma.core.format

import java.util.Locale

/**
 * Links steps to the ingredients they name, whatever the ending ("Zwiebeln") and inside German compounds ("Knoblauchzehe").
 * When in doubt, a step gets no link rather than a wrong one.
 */
object StepLinks {
    /** Indexes of the [ingredients] each step mentions, in ingredient order. */
    fun of(ingredients: List<String>, steps: List<String>): List<List<Int>> {
        val names = ingredients.map(::nameWords)
        return steps.map { step -> mentions(names, step).map { it.ingredient }.distinct().sorted() }
    }

    /** How a word of a step names a word of an ingredient. */
    enum class Match {
        /** The same word, whatever its ending: "Zwiebeln" for "Zwiebel". */
        Same,

        /** A broader word the ingredient's ends with: "Spinat" for "Blattspinat". */
        Broader,

        /** A compound built on the ingredient's word, for a part, product or kind of it: "Knoblauchzehen", "Hefewasser". */
        Built,

        /** The whole food of an ingredient counted in pieces: "Knoblauch" for "Knoblauchzehen". */
        Whole,
    }

    /** [name] indexes the ingredient's name words. */
    class Mention(
        val ingredient: Int,
        val name: Int,
        val range: IntRange,
        val match: Match,
    )

    /** [names] holds each ingredient's name words; mentions come in step order. */
    fun mentions(names: List<List<String>>, step: String): List<Mention> {
        val known = names.flatten().map(::stem).toSet()
        return Word
            .findAll(step)
            .flatMap { found ->
                val word = found.value.lowercase(Locale.ROOT)
                val stem = stem(word)
                names.flatMapIndexed { ingredient, words ->
                    words.mapIndexedNotNull { index, name ->
                        val match =
                            when {
                                stem(name) == stem -> Match.Same

                                piece(name, word) -> Match.Whole

                                // An exact name of one ingredient is not read as part of another's compound.
                                stem in known -> null

                                else -> compound(word, name)
                            }
                        match?.let { Mention(ingredient, index, found.range, it) }
                    }
                }
            }.toList()
    }

    fun nameWords(line: String): List<String> = words(namePart(line)).filter(::names)

    /** Drops the amount and anything after a comma or bracket. */
    internal fun namePart(line: String): String {
        val text = line.withoutPictographs()
        val rest = LeadingQuantityParser.parse(text)?.rest ?: text
        return rest.substringBefore(',').substringBefore('(')
    }

    /** Whether lowercase [word] names food rather than a unit or a description. */
    fun names(word: String): Boolean = word.length >= MIN_WORD && word !in IngredientFormatter.KnownUnits && !describes(word)

    /** Whether lowercase [word] only describes, like "fresh" or "gehackt". */
    fun describes(word: String): Boolean = stem(word) in Fillers

    /** Matches a German compound and its base either way round, like "spinat" and "blattspinat". */
    private fun compound(word: String, name: String): Match? =
        when {
            word == name -> null

            // A German compound's last part names the food, even a short one like "Mehl" of "Weizenmehl".
            word.length >= MIN_HEAD && name.length >= MIN_COMPOUND && name.endsWith(word) -> Match.Broader

            minOf(word.length, name.length) < MIN_COMPOUND -> null

            word.startsWith(name) || word.endsWith(name) -> Match.Built

            else -> null
        }

    /** Whether [name] counts pieces of [word]'s food, like "knoblauchzehen" of "knoblauch", unlike "tomatenmark". */
    internal fun piece(name: String, word: String): Boolean {
        val whole = listOf(word, stem(word)).firstOrNull { it.length > MIN_WORD && name.length > it.length && name.startsWith(it) }
        return whole != null && stem(name.substring(whole.length)).let { rest -> Pieces.any { rest.endsWith(it) } }
    }

    private fun words(text: String): List<String> = Word.findAll(text).map { it.value.lowercase(Locale.ROOT) }.toList()

    /**
     * Strips up to two plural or inflection endings so "Zwiebeln" meets "Zwiebel" and "geriebener" "gerieben".
     * Both sides of a comparison are stemmed, so a stem need not be a real word.
     */
    fun stem(word: String): String {
        if (word.endsWith("ies") && word.length - 3 >= MIN_STEM) return word.dropLast(3) + "y"
        var stem = word
        repeat(2) {
            val ending = Endings.firstOrNull { stem.endsWith(it) && stem.length - it.length >= MIN_STEM } ?: return stem
            stem = stem.dropLast(ending.length)
        }
        return stem
    }

    val Word = Regex("""\p{L}+""")

    /** Longest first, so "es" goes before "s". */
    private val Endings = listOf("es", "en", "er", "e", "s", "n")

    private const val MIN_WORD = 3
    private const val MIN_STEM = 3

    /** Minimum length of both words for a compound match. */
    private const val MIN_COMPOUND = 5

    /** Minimum length of a compound's last part, short enough for "Mehl" and "Reis". */
    private const val MIN_HEAD = 4

    /** German piece words at the end of compounds: "Knoblauchzehen", "Vanilleschote", "Hähnchenbrustfilets". */
    private val Pieces =
        listOf(
            "zehe",
            "schote",
            "stange",
            "stängel",
            "zweig",
            "blatt",
            "blätter",
            "scheibe",
            "würfel",
            "ring",
            "filet",
            "stück",
            "knolle",
            "kolben",
            "staude",
            "keule",
            "schenkel",
            "brust",
            "brüste",
            "kopf",
            "köpfe",
        ).map(::stem)

    /** English and German words that describe rather than name, compared by stem. */
    private val Fillers =
        listOf(
            "and",
            "or",
            "of",
            "the",
            "for",
            "with",
            "into",
            "without",
            "about",
            "some",
            "few",
            "plus",
            "more",
            "extra",
            "optional",
            "fresh",
            "freshly",
            "dried",
            "chopped",
            "finely",
            "roughly",
            "sliced",
            "diced",
            "minced",
            "grated",
            "ground",
            "peeled",
            "large",
            "medium",
            "small",
            "whole",
            "soft",
            "hard",
            "cold",
            "warm",
            "hot",
            "room",
            "temperature",
            "taste",
            "serving",
            "frying",
            "piece",
            "round",
            "red",
            "green",
            "yellow",
            "white",
            "black",
            "und",
            "oder",
            "mit",
            "ohne",
            "für",
            "aus",
            "von",
            "zum",
            "zur",
            "vom",
            "der",
            "die",
            "das",
            "den",
            "dem",
            "des",
            "ein",
            "einem",
            "etwa",
            "etwas",
            "einige",
            "wenig",
            "nach",
            "geschmack",
            "frisch",
            "gehackt",
            "fein",
            "grob",
            "gerieben",
            "gewürfelt",
            "geschält",
            "gepresst",
            "gemahlen",
            "getrocknet",
            "klein",
            "groß",
            "mittelgroß",
            "weich",
            "kalt",
            "zimmerwarm",
            "rot",
            "grün",
            "gelb",
            "weiß",
            "schwarz",
            "bio",
        ).map(::stem).toSet()
}
