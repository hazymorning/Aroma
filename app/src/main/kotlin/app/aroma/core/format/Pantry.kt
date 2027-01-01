package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.PantryFood
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.PantryNeed
import app.aroma.core.model.PantryRecipe
import app.aroma.core.model.PantryWord
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.Staple
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Matches what the user has at hand against recipes and lists what each still needs.
 * When in doubt a line counts as missing, since "Kokosmilch" is no "Milch".
 */
object Pantry {
    fun needs(ingredients: List<Ingredient>): List<PantryNeed> = ingredients.flatMap(::needs)

    /** "Salz und Pfeffer" needs both, "Butter oder Margarine" either, and a note like "oder Margarine" adds an option. */
    private fun needs(ingredient: Ingredient): List<PantryNeed> {
        val line = IngredientFormatter.format(ingredient, 1.0, Locale.ROOT)
        val text = line.naming.ifBlank { ingredient.linkedRecipe.orEmpty().withoutPictographs() }.trim()
        if (line.text.isNotBlank() && !ingredient.canBeBought) return emptyList()
        val whole = listOfNotNull(line.unit, text, line.note).joinToString(" ").lowercase(Locale.ROOT)
        val food = ingredient.food?.takeIf { foodWords(it.name).isNotEmpty() }
        val wanted: List<Pair<String, List<String>>> =
            if (food == null) {
                val foods = FoodWords.food(text).split(And).map(::name)
                foods.map { it to it.split(Or) }
            } else {
                val instead = OrFirst.matchEntire(line.note.orEmpty())?.groupValues?.get(1)
                listOf(text to listOfNotNull(food.name, food.pluralName).distinct() + instead?.let { name(it).split(Or) }.orEmpty())
            }
        return wanted.mapNotNull { (label, names) ->
            val options = names.mapNotNull { food(it, whole) }
            if (options.isEmpty()) null else PantryNeed(label, options, optional = OptionalPhrases.containsMatchIn(fold(whole)))
        }
    }

    /**
     * Recipes using any of [have], fewest missing first, then the most used, favourites and by name.
     * Lines covered by [staples] count neither as missing nor as used.
     */
    fun matches(recipes: List<PantryRecipe>, have: List<String>, staples: Set<Staple>): List<PantryMatch> {
        val picks = picks(have)
        val foods = recipes.flatMapTo(mutableSetOf()) { recipe -> recipe.needs.flatMap { it.options } }
        val atHand = foods.filterTo(mutableSetOf()) { it.isAmong(picks) }
        return recipes
            .mapNotNull { match(it, atHand, staples) }
            .sortedWith(
                compareBy<PantryMatch> { it.missing.size }
                    .thenByDescending { it.uses }
                    .thenByDescending { it.recipe.isFavorite }
                    .thenBy(Collator.getInstance()) { it.recipe.name },
            )
    }

    private fun match(recipe: PantryRecipe, atHand: Set<PantryFood>, staples: Set<Staple>): PantryMatch? {
        val (covered, missing) =
            recipe.needs.filterNot { it.optional || it.answeredBy(staples) }.partition { need -> need.options.any { it in atHand } }
        if (covered.isEmpty()) return null
        return PantryMatch(recipe.summary, covered.size, missing.distinctBy { key(it.options.first().identity) }.map { it.label })
    }

    /** True when each food the line names is in [staples] or [have]; a line with no recognisable food is never at hand. */
    fun atHand(ingredient: Ingredient, have: List<String>, staples: Set<Staple>): Boolean {
        val needs = needs(ingredient)
        val picks = picks(have)
        return needs.isNotEmpty() && needs.all { need -> need.answeredBy(staples) || need.options.any { it.isAmong(picks) } }
    }

    /** What each of the [ingredients] still lacks, by its place. A line that lacks nothing or names no food is left out. */
    fun missing(ingredients: List<Ingredient>, have: List<String>, staples: Set<Staple>): Map<Int, List<String>> {
        val picks = picks(have)
        return ingredients
            .mapIndexed { index, ingredient ->
                val open = needs(ingredient).filterNot { it.optional || it.answeredBy(staples) }
                index to open.filter { need -> need.options.none { it.isAmong(picks) } }.map { it.label }
            }.filter { (_, foods) -> foods.isNotEmpty() }
            .toMap()
    }

    /** Those of the [foods] that the [items] of a shopping list name. An item may be for some of the [recipes]. */
    fun listed(foods: Collection<String>, items: List<ShoppingItem>, recipes: List<PantryRecipe>): Set<String> {
        val named =
            items.flatMap { item ->
                val line = Ingredient(id = item.id, quantity = item.quantity, unit = item.unit, food = item.food, note = item.note)
                needs(line).map { it.label } + listOfNotNull(item.foodOf(recipes))
            }
        val there = named.mapTo(mutableSetOf()) { key(Pick(it).identity) }
        return foods.filterTo(mutableSetOf()) { key(Pick(it).identity) in there }
    }

    /** An item from Mealie is one text, "Feta zerbröselt". Its recipe tells the food, the longest one, as "Butter beans" are no butter. */
    private fun ShoppingItem.foodOf(recipes: List<PantryRecipe>): String? {
        if (food != null || recipeNames.isEmpty()) return null
        val text = "${IngredientFormatter.format(this, Locale.ROOT).text} "
        val needs = recipes.filter { it.summary.name in recipeNames }.flatMap { it.needs }
        return needs.map { it.label }.filter { text.startsWith("$it ") }.maxByOrNull { it.length }
    }

    private fun PantryNeed.answeredBy(staples: Set<Staple>): Boolean = options.any { food -> food.staples.any { it in staples } }

    /** Non-staple foods of [recipes] for the user to pick, named as most often written, most used first. */
    fun vocabulary(recipes: List<PantryRecipe>, staples: Set<Staple>): List<PantryWord> =
        recipes
            .flatMap { recipe ->
                recipe.needs
                    .filterNot { it.answeredBy(staples) }
                    .flatMap { it.options }
                    .map { recipe.summary.id to it }
            }.groupBy { (_, food) -> key(food.identity) }
            .map { (key, uses) ->
                val names = uses.groupingBy { (_, food) -> spelled(food) }.eachCount()
                // On a tie, prefer the longer spelling, usually the plural: "Eier" over "Ei".
                val name = names.entries.maxWith(compareBy({ it.value }, { it.key.length })).key
                PantryWord(name, recipes = uses.distinctBy { (recipe) -> recipe }.size, key = key)
            }.sortedWith(compareByDescending<PantryWord> { it.recipes }.thenBy(Collator.getInstance()) { it.name })

    /**
     * The words that start with the last food of the [query], then those that hold it ("tomat" in "Kirschtomaten"), then
     * one-letter typos.
     */
    fun suggestions(vocabulary: List<PantryWord>, query: String, limit: Int): List<PantryWord> {
        val typed = fold(lastFood(query).trim().lowercase(Locale.ROOT))
        val words = vocabulary.map { it to fold(it.name.lowercase(Locale.ROOT)) }
        val starts = words.filter { (_, name) -> name.split(' ').any { it.startsWith(typed) } }
        val holds = words.filter { (_, name) -> typed in name }
        val mistyped = if (typed.length < TYPO_FROM) emptyList() else words.filter { (_, name) -> name.split(' ').any { typo(it, typed) } }
        return (starts + holds + mistyped).map { it.first }.distinct().take(limit)
    }

    /** The food that is still being typed. Behind a comma there is none yet. */
    private fun lastFood(query: String): String = query.split(Separators).last()

    /** What was typed before that food: the "Zucchini, " of "Zucchini, fe". */
    fun beforeLast(query: String): String = query.dropLast(lastFood(query).length)

    /** Whether [typed] is the [word] or its beginning with one mistake: "zuchi" for "Zucchini". */
    private fun typo(word: String, typed: String): Boolean =
        listOf(word.take(typed.length), word.take(typed.length + 1), word).any { oneEdit(it, typed) }

    private fun oneEdit(a: String, b: String): Boolean {
        val start = a.commonPrefixWith(b).length
        val end = a.drop(start).commonSuffixWith(b.drop(start)).length
        val one = a.substring(start, a.length - end)
        val other = b.substring(start, b.length - end)
        return maxOf(one.length, other.length) <= 1 || (one.length == 2 && one == other.reversed())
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
                val words = part.split(AnySpace)
                if (known(part) == null && words.all { known(it) != null }) words else listOf(part)
            }.map { part -> known(part)?.name ?: if (' ' in part) part else part.capitalised() }
            .distinctBy { key(Pick(it).identity) }
    }

    fun sameFood(a: String, b: String): Boolean = key(Pick(a).identity) == key(Pick(b).identity)

    /** A food the user typed, read like a recipe line: "2 Eier" gives the word "eier". */
    private class Pick(typed: String) {
        private val named = foodWords(name(typed))
        val words = named.map { it.key }
        val identity = identity(named)
    }

    private fun picks(have: List<String>): List<Pick> = have.map(::Pick).filter { it.words.isNotEmpty() }

    /**
     * Each side must hold the other's identity words, so "coconut milk" is no milk but "chicken breasts" are chicken.
     * Compounds count only whole ("Kokosmilch" is no "Milch"), while pieces count as their food ("Knoblauchzehen").
     */
    private fun PantryFood.isAmong(picks: List<Pick>): Boolean =
        picks.any { pick ->
            identity.all { word -> pick.words.any { same(it, word) } } && pick.identity.all { word -> words.any { same(it, word) } }
        }

    private fun same(a: String, b: String): Boolean =
        key(a) == key(b) || FoodWords.isPiece(a, of = b, FoodWords.stem(b)) || FoodWords.isPiece(b, of = a, FoodWords.stem(a))

    /**
     * Words that tell a food apart. German: capitalised nouns and what follows them ("Crème fraîche"), not adjectives before.
     * English: the last word, or the word before a cut ("chicken breasts"). [MarkerKeys] count in both ("coconut milk").
     */
    private fun identity(words: List<FoodWord>): List<String> {
        val lastNoun = words.indexOfLast { it.isCapitalised }
        val head = if (words.size > 1 && words.last().key in Cuts) words.size - 2 else words.size - 1
        val telling =
            words
                .filterIndexed { index, word ->
                    key(word.key) in MarkerKeys || if (lastNoun < 0) index == head else word.isCapitalised || index > lastNoun
                }.map { it.key }
        return telling.filterNot { it in Cuts && telling.size > 1 }.ifEmpty { words.takeLast(1).map { it.key } }
    }

    private fun key(words: List<String>): String = words.joinToString(" ") { key(it) }

    /** How the user finds the food: "Zwiebeln" for "große Zwiebeln". */
    private fun spelled(food: PantryFood): String =
        FoodWords
            .of(food.label)
            .filter { it.key in food.identity }
            .distinctBy { it.key }
            .joinToString(" ") { it.written }
            .capitalised()

    private fun food(text: String, line: String): PantryFood? {
        val words = foodWords(text).ifEmpty { return null }
        val keys = words.map { it.key }
        return PantryFood(text.trim(), keys, identity(words), Staples.of(keys, line))
    }

    /** The food of a [line], without its amount and measure: "gestr. Salz" of "1 TL, gestr. Salz". */
    private fun name(line: String): String {
        val food = FoodWords.food(LeadingQuantityParser.parse(line)?.rest ?: line)
        return IngredientFormatter.splitUnit(food.substringAfterLast(',').trim()).second
    }

    private fun foodWords(text: String): List<FoodWord> = FoodWords.of(text).filter { it.namesFood }

    /** The same for every spelling of a food, as in "Möhren", "möhre" and "Mohren". */
    internal fun key(word: String): String =
        Keys.getOrPut(word) { fold(FoodWords.stem(word.lowercase(Locale.ROOT))).let { IrregularPlurals[it] ?: it } }

    private fun fold(text: String): String = text.replace("ß", "ss").withoutAccents()

    private fun String.capitalised(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

    private val Keys = ConcurrentHashMap<String, String>()

    private val IrregularPlurals = mapOf("eier" to "ei")

    /** Piece words, after the food in English ("chicken breasts") and before it in German ("1 Knolle Knoblauch", "1 Kugel Mozzarella"). */
    private val Cuts =
        words(
            """
            knolle knollen kopf köpfe staude stauden kolben keule keulen schote schoten ring ringe kugel kugeln rolle rollen beutel
            tüte tüten flasche flaschen schuss spritzer
            breast breasts thigh thighs fillet fillets filet filets leg legs wing wings drumstick drumsticks leaf leaves stalk stalks
            head heads floret florets
            """,
        )

    /** Words that make the next food a different one: "coconut milk", "sweet potatoes", "passierte Tomaten". */
    private val MarkerKeys =
        words(
            """
            coconut almond oat soy soja peanut erdnuss kokos mandel hafer cashew rice cream sour saure ice baking condensed evaporated
            powdered icing tomato fish oyster hoisin worcestershire sesame chili chilli sweet spring goat blue cottage puff passierte
            lemon lime apple maple pumpkin poppy sunflower
            """,
        ).map(::key).toSet()

    private val And = Regex("""\s+(?:und|and|&)\s+""", RegexOption.IGNORE_CASE)
    private val Or = Regex("""\s+(?:oder|or|bzw\.)\s+""", RegexOption.IGNORE_CASE)

    /** A note that offers another food: "oder Margarine". */
    private val OrFirst = Regex("""(?:oder|or|bzw\.)\s+(.+)""", RegexOption.IGNORE_CASE)

    private val Separators = Regex("""\s*[,;\n]\s*|\s+(?:und|and|sowie|&)\s+""", RegexOption.IGNORE_CASE)

    private val OptionalPhrases =
        Regex(
            fold(
                "optional|nach belieben|nach wunsch|nach geschmack|wer mag|falls vorhanden|zum garnieren|zum servieren|" +
                    "zum bestreuen|zum bestäuben|zum dekorieren|zum verzieren|zur deko|zum anrichten|for garnish|to garnish|" +
                    "for serving|to serve|if desired|to taste|for decoration|for dusting|for sprinkling|for topping",
            ),
        )

    /** Shorter words are too much alike to be read as typos. */
    private const val TYPO_FROM = 4
}
