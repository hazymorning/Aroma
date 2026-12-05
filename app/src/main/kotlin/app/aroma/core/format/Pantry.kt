package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.PantryFood
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.PantryWord
import app.aroma.core.model.Recipe
import app.aroma.core.model.Staple
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * What the user has at hand, held against the recipes: which of them it goes into and what each still
 * needs. A recipe's lines are read as its list shows them, taken apart into amount, unit and food or
 * not (see [needs]). One of the user's ingredients covers a line only where the two name the same food
 * (see [covers]): where in doubt, a line counts as missing rather than as there, as "Kokosmilch" is no
 * "Milch".
 */
object Pantry {
    /** What [recipe] asks for, line by line in the order of its list; a line that names no food asks for nothing. */
    fun needs(recipe: Recipe): List<PantryNeed> = recipe.ingredients.flatMap(::needs)

    /**
     * What one line asks for. A parsed line asks for its food, or for the one its note offers instead, as
     * "oder Margarine". A line of text asks for each food its name joins with "und", and for any one of those
     * it joins with "oder": "Salz und Pfeffer" asks for two, "Butter oder Margarine" for either. A heading
     * such as "Für die Soße:" asks for nothing.
     */
    fun needs(ingredient: Ingredient): List<PantryNeed> {
        val line = IngredientFormatter.format(ingredient, 1.0, Locale.ROOT)
        val text = line.text.ifBlank { ingredient.linkedRecipe?.name.orEmpty() }.trim()
        if (text.isEmpty() || (!ingredient.isParsed && text.endsWith(':'))) return emptyList()
        val whole = listOfNotNull(text, line.note).joinToString(" ")
        val unit = line.unit ?: leadingUnit(text)
        val optional = optional(whole)
        val food = ingredient.food
        if (food != null && food.name.isNotBlank()) {
            val instead = OrFirst.matchEntire(line.note.orEmpty().trim())?.groupValues?.get(1)
            val options =
                listOfNotNull(food.name, food.pluralName).distinct().mapNotNull { food(it, whole, unit) } +
                    instead?.let { name(it).split(Or).mapNotNull { other -> food(other, whole, unit) } }.orEmpty()
            return if (options.isEmpty()) emptyList() else listOf(PantryNeed(text, options, optional))
        }
        return name(text).split(And).mapNotNull { part ->
            val options = part.split(Or).mapNotNull { food(it, whole, unit) }
            if (options.isEmpty()) null else PantryNeed(part.trim(), options, optional)
        }
    }

    /**
     * The recipes [have] goes into, the best first: those that miss least, then those that use most of it,
     * then the saved ones, then by name, so that rows never swap places between two equal ones. A line
     * [staples] answer is neither missing nor one of the user's; a recipe that uses none of [have] is left out.
     */
    fun matches(
        recipes: List<PantryRecipe>,
        have: List<String>,
        staples: Set<Staple>,
        saved: Set<String> = emptySet(),
        locale: Locale = Locale.getDefault(),
    ): List<PantryMatch> {
        val picks = have.map(::Pick).filter { it.words.isNotEmpty() }
        if (picks.isEmpty()) return emptyList()
        val byName = Collator.getInstance(locale)
        return recipes
            .mapNotNull { match(it, picks, staples) }
            .sortedWith(
                compareBy<PantryMatch> { it.missing.size }
                    .thenByDescending { it.uses }
                    .thenByDescending { it.recipe.id in saved }
                    .thenBy(byName) { it.recipe.name },
            )
    }

    private fun match(recipe: PantryRecipe, picks: List<Pick>, staples: Set<Staple>): PantryMatch? {
        var uses = 0
        val missing = linkedMapOf<String, String>()
        recipe.needs.forEach { need ->
            if (need.optional || need.answeredBy(staples)) return@forEach
            if (need.options.any { food -> picks.any { covers(it, food) } }) {
                uses++
            } else {
                missing.putIfAbsent(key(need.options.first().identity), need.label)
            }
        }
        return if (uses == 0) null else PantryMatch(recipe.summary, uses, missing.values.toList())
    }

    private fun PantryNeed.answeredBy(staples: Set<Staple>): Boolean = options.any { food -> food.staples.any { it in staples } }

    /**
     * Whether the line [ingredient] asks only for what is at hand: each food it names one of the [staples]
     * or one of [have], so it need not be bought. A line that names no food Aroma can tell asks for
     * something all the same.
     */
    fun atHand(ingredient: Ingredient, have: List<String>, staples: Set<Staple>): Boolean {
        val needs = needs(ingredient)
        if (needs.isEmpty()) return false
        val picks = have.map(::Pick).filter { it.words.isNotEmpty() }
        return needs.all { need -> need.answeredBy(staples) || need.options.any { food -> picks.any { covers(it, food) } } }
    }

    /**
     * Every food the [recipes] ask for that is not one of the [staples], as the user can say they have it:
     * named as the recipes most often write it, the most used first.
     */
    fun vocabulary(recipes: List<PantryRecipe>, staples: Set<Staple>, locale: Locale = Locale.getDefault()): List<PantryWord> {
        val tallies = linkedMapOf<String, Tally>()
        recipes.forEach { recipe ->
            recipe.needs.forEach { need ->
                if (need.answeredBy(staples)) return@forEach
                need.options.forEach { food ->
                    val tally = tallies.getOrPut(key(food.identity)) { Tally() }
                    tally.recipes += recipe.summary.id
                    tally.names.merge(display(food.label, food.identity), 1, Int::plus)
                }
            }
        }
        val byName = Collator.getInstance(locale)
        // Of two ways to write a food equally often, the longer, which is the plural as a rule: "Eier" rather than "Ei".
        return tallies
            .map { (key, tally) ->
                PantryWord(
                    tally.names.entries
                        .maxWith(compareBy({ it.value }, { it.key.length }))
                        .key,
                    tally.recipes.size,
                    key,
                )
            }.sortedWith(compareByDescending<PantryWord> { it.recipes }.thenBy(byName) { it.name })
    }

    private class Tally(val names: MutableMap<String, Int> = linkedMapOf(), val recipes: MutableSet<String> = mutableSetOf())

    /**
     * What to offer for [query] from the [vocabulary], without what the user already [has]. Without a query,
     * the most used foods; with one, those that start so first, then those that hold it, as "tomat" holds in
     * "Kirschtomaten", then those it misses by one letter, each in the vocabulary's order.
     */
    fun suggestions(vocabulary: List<PantryWord>, query: String, has: List<String>, limit: Int): List<PantryWord> {
        val had = has.mapTo(mutableSetOf()) { key(Pick(it).identity) }
        val open = vocabulary.filter { it.key !in had }
        val typed = fold(query.trim().lowercase(Locale.ROOT))
        if (typed.isEmpty()) return open.take(limit)
        return open
            .map { it to score(fold(it.name.lowercase(Locale.ROOT)), typed) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(limit)
            .map { it.first }
    }

    private fun score(name: String, typed: String): Int {
        val parts = name.split(' ')
        return when {
            parts.any { it.startsWith(typed) } -> STARTS
            name.contains(typed) -> HOLDS
            typed.length >= TYPO_FROM && parts.any { typo(it, typed) } -> MISTYPED
            else -> 0
        }
    }

    /** Whether [word] reads as [typed] with one letter wrong, missing, added or two swapped: as typed so far, or whole. */
    private fun typo(word: String, typed: String): Boolean =
        listOf(word.take(typed.length), word.take(typed.length + 1), word).any { distance(it, typed) <= 1 }

    /** How many letters to change, add, drop or swap to make [a] into [b]. */
    private fun distance(a: String, b: String): Int {
        val d =
            Array(a.length + 1) { i ->
                IntArray(b.length + 1) { j ->
                    if (i == 0) {
                        j
                    } else if (j == 0) {
                        i
                    } else {
                        0
                    }
                }
            }
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
        }
        return d[a.length][b.length]
    }

    /**
     * What the user typed, as the foods it names: parted at commas and at "und", and at its spaces where it
     * is no food of the [vocabulary] as a whole but each of its words is one, so "Zucchini Feta Reis" makes
     * three and "Creme fraiche" stays one. Each is named as the vocabulary names it, where it has it.
     */
    fun parse(text: String, vocabulary: List<PantryWord>): List<String> {
        val byWords = vocabulary.associateBy { key(Pick(it.name).words) }
        val byIdentity = vocabulary.associateBy { it.key }

        fun known(part: String): PantryWord? = Pick(part).let { byWords[key(it.words)] ?: byIdentity[key(it.identity)] }
        return text
            .split(Separators)
            .map { it.trim() }
            .filter { Pick(it).words.isNotEmpty() }
            .flatMap { part ->
                val tokens = part.split(Whitespace)
                if (known(part) == null && tokens.size > 1 && tokens.all { known(it) != null }) tokens else listOf(part)
            }.map { part -> known(part)?.name ?: if (part.contains(' ')) part else part.replaceFirstChar { it.titlecase(Locale.ROOT) } }
            .distinctBy { key(Pick(it).identity) }
    }

    /** Whether the user's [a] and [b] name one food, so that one of them is enough. */
    fun sameFood(a: String, b: String): Boolean = key(Pick(a).identity) == key(Pick(b).identity)

    /** A food as the user names it: the [words] of its [name], read as a line's are ("2 Eier" is "eier"), and its [identity]. */
    class Pick(val name: String) {
        private val named = name(name)
        val words: List<String> = words(named)
        val identity: List<String> = identity(named, words)
    }

    /**
     * Whether the user's [pick] covers a line's [food]: the two name each other by the words that tell what they
     * are. A word that only describes a food is left out of those ("festkochende Kartoffeln" are Kartoffeln,
     * "chicken breasts" are chicken), one that makes it another food is not: "coconut milk" is no milk, "sweet
     * potatoes" are no potatoes. A compound counts only whole: "Kokosmilch" is no "Milch", "Kirschtomaten" are no
     * "Tomaten". A piece counts as the food it comes from: "Knoblauchzehen" are Knoblauch.
     */
    internal fun covers(pick: Pick, food: PantryFood): Boolean =
        pick.words.isNotEmpty() &&
            food.identity.all { word -> pick.words.any { same(it, word) } } &&
            pick.identity.all { word -> food.words.any { same(it, word) } }

    private fun same(a: String, b: String): Boolean = key(a) == key(b) || StepLinks.piece(a, b) || StepLinks.piece(b, a)

    /**
     * The words of a food's name [label], whose name [words] these are, that tell it from other foods. German
     * writes its nouns with a capital: they tell it, with what follows the last of them ("Crème fraîche"), while a
     * word before them without one describes it ("festkochende Kartoffeln"). Without a capital, as English writes
     * foods, the last word tells it, or the one before an English cut ("chicken breasts"). Anywhere, a word that
     * makes the food another one tells it too ("coconut milk", "passierte Tomaten").
     */
    private fun identity(label: String, words: List<String>): List<String> {
        if (words.isEmpty()) return words
        val written =
            StepLinks.Word
                .findAll(
                    label.withoutPictographs(),
                ).map { it.value }
                .filter { it.lowercase(Locale.ROOT) in words }
                .toList()
        val capitals = written.indices.filter { written[it].first().isUpperCase() }
        val telling =
            if (capitals.isEmpty()) {
                val head = headOf(words)
                words.filterIndexed { index, word -> index == head || (index < head && key(word) in MarkerKeys) }
            } else {
                written
                    .filterIndexed { index, word -> index in capitals || index > capitals.last() || key(word) in MarkerKeys }
                    .map { it.lowercase(Locale.ROOT) }
            }
        return telling.filterNot { it in Cuts && telling.size > 1 }.ifEmpty { words.takeLast(1) }
    }

    /** Where the word that tells an English food stands among its [words]: the last, or the one before a cut. */
    private fun headOf(words: List<String>): Int = if (words.size > 1 && words.last() in Cuts) words.size - 2 else words.size - 1

    private fun key(words: List<String>): String = words.joinToString(" ") { key(it) }

    /** The food's name as [label] writes the words of its [identity], with a capital first, as a word to tap. */
    private fun display(label: String, identity: List<String>): String {
        val written =
            StepLinks.Word
                .findAll(label)
                .map { it.value }
                .filter { it.lowercase(Locale.ROOT) in identity }
                .toList()
        val name = written.distinctBy { it.lowercase(Locale.ROOT) }.ifEmpty { identity }.joinToString(" ")
        return name.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    /** The food [text] names, with the [staples][Staples] it counts as, judged by its whole [line] and [unit]; null if it names none. */
    private fun food(text: String, line: String, unit: String?): PantryFood? {
        val label = text.trim()
        val words = words(label)
        if (words.isEmpty()) return null
        val staples = Staples.of(words, line.lowercase(Locale.ROOT), unit?.trimEnd('.')?.lowercase(Locale.ROOT))
        return PantryFood(label, words, identity(label, words), staples)
    }

    /**
     * The part of a line that names its foods: without an amount at its start, what follows a comma or stands in
     * brackets, and what it is for: "Mehl zum Bestäuben", "Pfeffer aus der Mühle", "salt to taste".
     */
    private fun name(text: String): String {
        val plain = text.withoutPictographs()
        val rest = (LeadingQuantityParser.parse(plain)?.rest ?: plain).trim()
        val named = (if (leadingUnit(rest) != null) rest.substringAfter(' ') else rest).substringBefore(',').substringBefore('(')
        val purpose = Purpose.find(named)?.takeIf { it.range.first > 0 }
        return (if (purpose != null) named.substring(0, purpose.range.first) else named).trim()
    }

    /** The unit a line starts with, as a line keeps "g rote Linsen" once its amount was taken apart; null where there is none. */
    private fun leadingUnit(text: String): String? {
        val first = text.trim().substringBefore(' ', missingDelimiterValue = "")
        return first.trimEnd('.').lowercase(Locale.ROOT).takeIf { it in IngredientFormatter.KNOWN_UNITS }
    }

    /** The words of [text] that name a food, in lower case, as [StepLinks] reads them; "Ei" and "Öl" too, which it finds too short. */
    fun words(text: String): List<String> =
        StepLinks.Word
            .findAll(text.withoutPictographs())
            .map { it.value.lowercase(Locale.ROOT) }
            .filter { (it.length >= MIN_WORD || it in ShortFoods) && it !in IngredientFormatter.KNOWN_UNITS && !StepLinks.describes(it) }
            .toList()

    /** Whether [line] says it is not needed: "optional", "nach Belieben", "zum Garnieren", "to serve". */
    private fun optional(line: String): Boolean {
        val plain = fold(line.lowercase(Locale.ROOT))
        return OptionalPhrases.any { it in plain }
    }

    /** A word as the pantry compares it: in lower case, without its endings (see [StepLinks.stem]), accents and umlauts. */
    internal fun key(word: String): String = fold(StepLinks.stem(word.lowercase(Locale.ROOT))).let { Irregular[it] ?: it }

    internal fun fold(text: String): String = Normalizer.normalize(text.replace("ß", "ss"), Normalizer.Form.NFD).replace(Marks, "")

    private val Marks = Regex("""\p{Mn}+""")

    /** Plurals the endings do not reach. */
    private val Irregular = mapOf("eier" to "ei")

    private const val MIN_WORD = 3

    /** Foods whose names are shorter than the words [StepLinks] reads. */
    private val ShortFoods = setOf("ei", "öl")

    /**
     * Words for a piece or a measure of a food rather than for the food: the English after it, "chicken breasts",
     * "bay leaf", the German before it, "1 Knolle Knoblauch", "1 Kopf Salat".
     */
    private val Cuts =
        setOf(
            "knolle",
            "knollen",
            "kopf",
            "köpfe",
            "staude",
            "stauden",
            "kolben",
            "keule",
            "keulen",
            "schote",
            "schoten",
            "ring",
            "ringe",
            "breast",
            "breasts",
            "thigh",
            "thighs",
            "fillet",
            "fillets",
            "filet",
            "filets",
            "leg",
            "legs",
            "wing",
            "wings",
            "drumstick",
            "drumsticks",
            "leaf",
            "leaves",
            "stalk",
            "stalks",
            "head",
            "heads",
            "floret",
            "florets",
        )

    /** Words that make the food after them another one: "coconut milk", "sweet potatoes", "passierte Tomaten". */
    private val MarkerKeys =
        listOf(
            "coconut",
            "almond",
            "oat",
            "soy",
            "soja",
            "peanut",
            "erdnuss",
            "kokos",
            "mandel",
            "hafer",
            "cashew",
            "rice",
            "cream",
            "sour",
            "saure",
            "ice",
            "baking",
            "condensed",
            "evaporated",
            "powdered",
            "icing",
            "tomato",
            "fish",
            "oyster",
            "hoisin",
            "worcestershire",
            "sesame",
            "chili",
            "chilli",
            "sweet",
            "spring",
            "goat",
            "blue",
            "cottage",
            "puff",
            "passierte",
        ).map(::key).toSet()

    /** What joins two foods a line asks for both of, and two it asks for either of. */
    private val And = Regex("""\s+(?:und|and|&)\s+""", RegexOption.IGNORE_CASE)
    private val Or = Regex("""\s+(?:oder|or|bzw\.)\s+""", RegexOption.IGNORE_CASE)

    /** A note that offers another food: "oder Margarine". */
    private val OrFirst = Regex("""(?:oder|or|bzw\.)\s+(.+)""", RegexOption.IGNORE_CASE)

    /** What starts the part of a line that says what a food is for: "zum Braten", "aus der Mühle", "for frying". */
    private val Purpose = Regex("""(?<!\p{L})(?:zum|zur|für|nach|aus|vom|mit|ohne|for|to|with|without)(?!\p{L})""", RegexOption.IGNORE_CASE)

    /** What parts several foods typed at once. */
    private val Separators = Regex("""\s*[,;\n]\s*|\s+(?:und|and|sowie|&)\s+""", RegexOption.IGNORE_CASE)
    private val Whitespace = Regex("""\s+""")

    /** What says a line is not needed, without accents and umlauts. */
    private val OptionalPhrases =
        listOf(
            "optional",
            "nach belieben",
            "nach wunsch",
            "nach geschmack",
            "wer mag",
            "falls vorhanden",
            "zum garnieren",
            "zum servieren",
            "zum bestreuen",
            "zum bestauben",
            "zum dekorieren",
            "zum verzieren",
            "zur deko",
            "zum anrichten",
            "for garnish",
            "to garnish",
            "for serving",
            "to serve",
            "if desired",
            "to taste",
            "for decoration",
            "for dusting",
            "for sprinkling",
            "for topping",
        )

    private const val STARTS = 3
    private const val HOLDS = 2
    private const val MISTYPED = 1

    /** The fewest letters typed before a word with one letter wrong is offered. */
    private const val TYPO_FROM = 4
}

/**
 * Which [Staple]s a food counts as. Each knows its words in German and English, as a recipe may be in either
 * whatever the app's language; a German compound ending in one counts too ("Olivenöl", "Meersalz"), unless
 * a part of it makes it something a kitchen does not always have ("Sesamöl", "Puderzucker").
 */
internal object Staples {
    /** The staples a food of these name [words] counts as, from its whole [line] in lower case and its [unit]. */
    fun of(words: List<String>, line: String, unit: String?): Set<Staple> {
        val head = words.last()
        val said = StepLinks.Word.findAll(line).mapTo(mutableSetOf()) { it.value }
        return buildSet {
            Rules.forEach { (staple, rule) -> if (rule.matches(words, head)) add(staple) }
            if (pepper(words, head, said)) add(Staple.Pepper)
            if (spice(words, head, said, unit)) add(Staple.Spices)
        }
    }

    /**
     * A staple's words: [german] ones count in compounds that end in them, where [compounds] says so, [english]
     * ones as whole words, and none where a word of the food holds one of [except].
     */
    private class Rule(
        val german: List<String>,
        val english: List<String>,
        val except: List<String> = emptyList(),
        val compounds: Boolean = true,
    ) {
        private val keys = (german + english).mapTo(mutableSetOf()) { Pantry.key(it) }

        fun matches(words: List<String>, head: String): Boolean {
            val named = Pantry.key(head) in keys || (compounds && german.any { head.length > it.length + 1 && head.endsWith(it) })
            return named && words.none { word -> except.any { it in word } }
        }
    }

    private val Rules =
        listOf(
            Staple.Salt to Rule(listOf("salz"), listOf("salt"), except = listOf("pökel", "nitrit", "curing")),
            Staple.Oil to
                Rule(
                    listOf("öl"),
                    listOf("oil"),
                    except =
                        listOf(
                            "sesam",
                            "kokos",
                            "coconut",
                            "trüffel",
                            "truffle",
                            "kürbiskern",
                            "pumpkin",
                            "walnuss",
                            "walnut",
                            "haselnuss",
                            "hazelnut",
                            "chili",
                            "erdnuss",
                            "peanut",
                            "leinöl",
                            "linseed",
                            "flaxseed",
                            "avocado",
                            "macadamia",
                            "argan",
                            "mandel",
                            "almond",
                            "pistazie",
                            "pistachio",
                        ),
                ),
            Staple.Water to
                Rule(listOf("wasser"), listOf("water"), except = listOf("rosen", "rose", "blüten", "blossom", "kokos", "coconut", "tonic")),
            Staple.Sugar to
                Rule(
                    listOf("zucker"),
                    listOf("sugar"),
                    except =
                        listOf(
                            "puder",
                            "vanill",
                            "gelier",
                            "hagel",
                            "kandis",
                            "powdered",
                            "icing",
                            "confectioner",
                            "kokosblüten",
                            "coconut",
                            "palm",
                        ),
                ),
            Staple.Flour to
                Rule(
                    listOf("mehl"),
                    listOf("flour"),
                    except =
                        listOf(
                            "mandel",
                            "almond",
                            "kokos",
                            "coconut",
                            "kichererbsen",
                            "chickpea",
                            "reis",
                            "rice",
                            "mais",
                            "corn",
                            "buchweizen",
                            "buckwheat",
                            "hafer",
                            "oat",
                            "soja",
                            "soy",
                            "lupinen",
                            "tapioka",
                            "tapioca",
                            "kartoffel",
                            "potato",
                        ),
                ),
            Staple.Butter to
                Rule(
                    listOf("butter"),
                    listOf("butter"),
                    except =
                        listOf(
                            "erdnuss",
                            "peanut",
                            "kakao",
                            "cocoa",
                            "mandel",
                            "almond",
                            "cashew",
                            "nuss",
                            "nut",
                            "apfel",
                            "apple",
                            "shea",
                            "kräuter",
                            "herb",
                            "knoblauch",
                            "garlic",
                        ),
                ),
            Staple.Eggs to Rule(listOf("ei", "eigelb", "eiweiß", "eiklar", "eidotter"), listOf("egg", "yolk"), compounds = false),
            Staple.Milk to
                Rule(
                    listOf("milch"),
                    listOf("milk"),
                    except =
                        listOf(
                            "kokos",
                            "coconut",
                            "mandel",
                            "almond",
                            "hafer",
                            "oat",
                            "soja",
                            "soy",
                            "reis",
                            "rice",
                            "butter",
                            "kondens",
                            "condensed",
                            "evaporated",
                            "dosen",
                            "cashew",
                        ),
                ),
            Staple.Vinegar to
                Rule(listOf("essig"), listOf("vinegar"), except = listOf("balsam", "reis", "rice", "sherry", "himbeer", "raspberry")),
            Staple.Stock to Rule(listOf("brühe", "fond", "bouillon", "brühwürfel"), listOf("stock", "broth", "bouillon")),
            Staple.Mustard to
                Rule(listOf("senf"), listOf("mustard"), except = listOf("saat", "körner", "korn", "samen", "seed", "pulver", "powder")),
            Staple.Honey to Rule(listOf("honig"), listOf("honey")),
        )

    /**
     * Pepper the spice: "Pfeffer" and what ends in it, peppercorns, and an English "pepper" alone where the line
     * gives no sign of the vegetable, such as "red" or "bell". "Peppers" are always the vegetable.
     */
    private fun pepper(words: List<String>, head: String, said: Set<String>): Boolean =
        head.endsWith("pfeffer") ||
            head.startsWith("pfefferk") ||
            head == "peppercorn" ||
            head == "peppercorns" ||
            (words == listOf("pepper") && said.none { it in Vegetable })

    private val Vegetable =
        setOf(
            "red",
            "green",
            "yellow",
            "orange",
            "bell",
            "sweet",
            "chili",
            "chilli",
            "jalapeno",
            "jalapeño",
            "roasted",
            "banana",
            "poblano",
            "habanero",
            "scotch",
            "serrano",
            "shishito",
        )

    /**
     * Spices and dried herbs. Most are spices by name; a powder or a seasoning by what it is, unless it is for
     * baking; herbs and what may as well be fresh, as "Paprika", only where the line says they are dried or ground,
     * or measures them in pinches or teaspoons, and nowhere it says they are fresh.
     */
    private fun spice(words: List<String>, head: String, said: Set<String>, unit: String?): Boolean {
        if (words.any { it in Spices }) return true
        val powder = head == "powder" || head.endsWith("pulver") || head == "seasoning" || head == "spice" || head.endsWith("gewürz")
        if (powder && words.none { word -> Baking.any { it in word } }) return true
        if (words.any { it == "flakes" || it.endsWith("flocken") } && words.any { it.startsWith("chil") || it == "pepper" }) return true
        if (words.none { it in Herbs }) return false
        val stems = said.mapTo(mutableSetOf()) { StepLinks.stem(it) }
        if (stems.any { it in FreshCues }) return false
        return stems.any { it in DriedCues } || unit in DriedUnits
    }

    private val Spices =
        setOf(
            "kreuzkümmel",
            "kümmel",
            "kurkuma",
            "zimt",
            "zimtstange",
            "zimtstangen",
            "muskat",
            "muskatnuss",
            "nelken",
            "gewürznelken",
            "gewürznelke",
            "lorbeer",
            "lorbeerblatt",
            "lorbeerblätter",
            "piment",
            "kardamom",
            "sternanis",
            "anis",
            "fenchelsamen",
            "senfsaat",
            "senfkörner",
            "bockshornklee",
            "cayenne",
            "cayennepfeffer",
            "oregano",
            "majoran",
            "bohnenkraut",
            "garam",
            "masala",
            "zaatar",
            "sumach",
            "sumac",
            "provence",
            "gewürzmischung",
            "cumin",
            "caraway",
            "turmeric",
            "cinnamon",
            "nutmeg",
            "allspice",
            "cardamom",
            "anise",
            "fenugreek",
            "marjoram",
            "bay",
        )

    /** Powders for baking rather than spices: "Backpulver", "Kakaopulver", "baking powder". */
    private val Baking = listOf("back", "baking", "kakao", "cocoa", "pudding", "custard", "protein", "milch", "milk")

    private val Herbs =
        setOf(
            "paprika",
            "chili",
            "chilli",
            "curry",
            "koriander",
            "coriander",
            "ingwer",
            "ginger",
            "thymian",
            "thyme",
            "rosmarin",
            "rosemary",
            "basilikum",
            "basil",
            "petersilie",
            "parsley",
            "dill",
            "minze",
            "mint",
            "salbei",
            "sage",
            "estragon",
            "tarragon",
            "kräuter",
            "herbs",
            "kerbel",
            "chervil",
            "liebstöckel",
        )

    private val DriedCues =
        listOf(
            "gemahlen",
            "getrocknet",
            "gerebelt",
            "edelsüß",
            "rosenscharf",
            "geräuchert",
            "dried",
            "ground",
            "smoked",
            "pulver",
            "powder",
            "flocken",
            "flakes",
        ).mapTo(mutableSetOf()) { StepLinks.stem(it) }

    private val FreshCues =
        listOf(
            "frisch",
            "fresh",
            "gehackt",
            "chopped",
            "gerieben",
            "grated",
            "minced",
            "gepresst",
            "blätter",
            "blatt",
            "leaves",
            "leaf",
            "bund",
            "bunch",
            "zweig",
            "zweige",
            "sprig",
            "sprigs",
            "stiel",
            "stiele",
            "stängel",
            "handvoll",
            "handful",
            "topf",
        ).mapTo(mutableSetOf()) { StepLinks.stem(it) }

    /** Measures dried spices come in. */
    private val DriedUnits =
        setOf("tl", "teelöffel", "teel", "msp", "messerspitze", "prise", "prisen", "tsp", "teaspoon", "teaspoons", "pinch")
}
