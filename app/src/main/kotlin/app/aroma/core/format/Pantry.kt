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
 * Matches what the user has at hand against recipes and lists what each still needs.
 * When in doubt a line counts as missing, since "Kokosmilch" is no "Milch" (see [covers]).
 */
object Pantry {
    fun needs(recipe: Recipe): List<PantryNeed> = recipe.ingredients.flatMap(::needs)

    /**
     * "Salz und Pfeffer" needs both, "Butter oder Margarine" either, and a note like "oder Margarine" adds an option.
     * Headings such as "Für die Soße:" need nothing.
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
     * Recipes using any of [have], fewest missing first; the name tiebreak keeps equal rows from swapping places.
     * Lines covered by [staples] count neither as missing nor as used.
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

    /** True when each food the line names is in [staples] or [have]; a line with no recognisable food is never at hand. */
    fun atHand(ingredient: Ingredient, have: List<String>, staples: Set<Staple>): Boolean {
        val needs = needs(ingredient)
        if (needs.isEmpty()) return false
        val picks = have.map(::Pick).filter { it.words.isNotEmpty() }
        return needs.all { need -> need.answeredBy(staples) || need.options.any { food -> picks.any { covers(it, food) } } }
    }

    /** Non-staple foods of [recipes] for the user to pick, named as most often written, most used first. */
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
        // On a tie, prefer the longer spelling, usually the plural: "Eier" over "Ei".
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

    /** Ranks prefix matches, then substrings ("tomat" in "Kirschtomaten"), then one-letter typos, skipping [has]. */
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

    /** Within one edit of [typed], against the word's prefix of that length or one more, or the whole word. */
    private fun typo(word: String, typed: String): Boolean =
        listOf(word.take(typed.length), word.take(typed.length + 1), word).any { distance(it, typed) <= 1 }

    /** Edit distance that counts swapping two adjacent letters as one edit. */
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
     * Splits at commas and "und", and at spaces when only the single words are known: "Zucchini Feta Reis" makes three.
     * Known foods take the [vocabulary]'s spelling.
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

    fun sameFood(a: String, b: String): Boolean = key(Pick(a).identity) == key(Pick(b).identity)

    /** A food the user typed, read like a recipe line: "2 Eier" gives the word "eier". */
    class Pick(val name: String) {
        private val named = name(name)
        val words: List<String> = words(named)
        val identity: List<String> = identity(named, words)
    }

    /**
     * Each side must hold the other's identity words, so "coconut milk" is no milk but "chicken breasts" are chicken.
     * Compounds count only whole ("Kokosmilch" is no "Milch"), while pieces count as their food ("Knoblauchzehen").
     */
    internal fun covers(pick: Pick, food: PantryFood): Boolean =
        pick.words.isNotEmpty() &&
            food.identity.all { word -> pick.words.any { same(it, word) } } &&
            pick.identity.all { word -> food.words.any { same(it, word) } }

    private fun same(a: String, b: String): Boolean = key(a) == key(b) || StepLinks.piece(a, b) || StepLinks.piece(b, a)

    /**
     * Words that tell a food apart. German: capitalised nouns and what follows them ("Crème fraîche"), not adjectives before.
     * English: the last word, or the word before a cut ("chicken breasts"). [MarkerKeys] count in both ("coconut milk").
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

    private fun headOf(words: List<String>): Int = if (words.size > 1 && words.last() in Cuts) words.size - 2 else words.size - 1

    private fun key(words: List<String>): String = words.joinToString(" ") { key(it) }

    /** Spells the [identity] words as [label] does, capitalised. */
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

    /** [line] and [unit] help decide the food's [Staples], such as dried rather than fresh herbs. */
    private fun food(text: String, line: String, unit: String?): PantryFood? {
        val label = text.trim()
        val words = words(label)
        if (words.isEmpty()) return null
        val staples = Staples.of(words, line.lowercase(Locale.ROOT), unit?.trimEnd('.')?.lowercase(Locale.ROOT))
        return PantryFood(label, words, identity(label, words), staples)
    }

    /** Strips the amount, what follows a comma or bracket, and the purpose: "Mehl zum Bestäuben", "salt to taste". */
    private fun name(text: String): String {
        val plain = text.withoutPictographs()
        val rest = (LeadingQuantityParser.parse(plain)?.rest ?: plain).trim()
        val named = (if (leadingUnit(rest) != null) rest.substringAfter(' ') else rest).substringBefore(',').substringBefore('(')
        val purpose = Purpose.find(named)?.takeIf { it.range.first > 0 }
        return (if (purpose != null) named.substring(0, purpose.range.first) else named).trim()
    }

    /** A leading unit, as in "g rote Linsen" left after the amount was split off. */
    private fun leadingUnit(text: String): String? {
        val first = text.trim().substringBefore(' ', missingDelimiterValue = "")
        return first.trimEnd('.').lowercase(Locale.ROOT).takeIf { it in IngredientFormatter.KNOWN_UNITS }
    }

    /** Lowercase food words as [StepLinks] reads them, plus "ei" and "öl", which it finds too short. */
    fun words(text: String): List<String> =
        StepLinks.Word
            .findAll(text.withoutPictographs())
            .map { it.value.lowercase(Locale.ROOT) }
            .filter { (it.length >= MIN_WORD || it in ShortFoods) && it !in IngredientFormatter.KNOWN_UNITS && !StepLinks.describes(it) }
            .toList()

    private fun optional(line: String): Boolean {
        val plain = fold(line.lowercase(Locale.ROOT))
        return OptionalPhrases.any { it in plain }
    }

    /** Comparison key: lowercase, stemmed (see [StepLinks.stem]), without accents or umlauts. */
    internal fun key(word: String): String = fold(StepLinks.stem(word.lowercase(Locale.ROOT))).let { Irregular[it] ?: it }

    internal fun fold(text: String): String = Normalizer.normalize(text.replace("ß", "ss"), Normalizer.Form.NFD).replace(Marks, "")

    private val Marks = Regex("""\p{Mn}+""")

    /** Plurals that stemming misses. */
    private val Irregular = mapOf("eier" to "ei")

    private const val MIN_WORD = 3

    /** Food names shorter than [MIN_WORD]. */
    private val ShortFoods = setOf("ei", "öl")

    /** Piece words, after the food in English ("chicken breasts") and before it in German ("1 Knolle Knoblauch"). */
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

    /** Words that make the next food a different one: "coconut milk", "sweet potatoes", "passierte Tomaten". */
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

    private val And = Regex("""\s+(?:und|and|&)\s+""", RegexOption.IGNORE_CASE)
    private val Or = Regex("""\s+(?:oder|or|bzw\.)\s+""", RegexOption.IGNORE_CASE)

    /** A note that offers another food: "oder Margarine". */
    private val OrFirst = Regex("""(?:oder|or|bzw\.)\s+(.+)""", RegexOption.IGNORE_CASE)

    /** Starts a purpose phrase: "zum Braten", "aus der Mühle", "for frying". */
    private val Purpose = Regex("""(?<!\p{L})(?:zum|zur|für|nach|aus|vom|mit|ohne|for|to|with|without)(?!\p{L})""", RegexOption.IGNORE_CASE)

    private val Separators = Regex("""\s*[,;\n]\s*|\s+(?:und|and|sowie|&)\s+""", RegexOption.IGNORE_CASE)
    private val Whitespace = Regex("""\s+""")

    /** Written without accents or umlauts, since lines are folded before matching. */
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

    /** Minimum query length for typo matches. */
    private const val TYPO_FROM = 4
}

/**
 * Which [Staple]s a food counts as, in German and English whatever the app language.
 * German compounds count too ("Olivenöl"), unless a part makes them less common ("Sesamöl", "Puderzucker").
 */
internal object Staples {
    /** [line] is the whole line in lower case, for cues such as "bell" pepper or "dried" herbs. */
    fun of(words: List<String>, line: String, unit: String?): Set<Staple> {
        val head = words.last()
        val said = StepLinks.Word.findAll(line).mapTo(mutableSetOf()) { it.value }
        return buildSet {
            Rules.forEach { (staple, rule) -> if (rule.matches(words, head)) add(staple) }
            if (pepper(words, head, said)) add(Staple.Pepper)
            if (spice(words, head, said, unit)) add(Staple.Spices)
        }
    }

    /** [german] words also match as compound endings if [compounds], [english] only whole; any [except] part vetoes. */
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

    /** Pepper the spice; a lone English "pepper" counts unless the line hints at the vegetable ("red", "bell"). */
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
     * Spices, powders not meant for baking, and herbs (or paprika) the line marks as dried or measures by pinch or teaspoon.
     * Any fresh cue, such as "Bund" or "gehackt", rules a herb out.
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

    private val DriedUnits =
        setOf("tl", "teelöffel", "teel", "msp", "messerspitze", "prise", "prisen", "tsp", "teaspoon", "teaspoons", "pinch")
}
