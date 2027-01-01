package app.aroma.core.format

import app.aroma.core.model.Ingredient
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import java.util.Locale

class ShownStep(
    val step: Step,
    val text: StyledText,
    val uses: List<Int>,
    val mentions: List<StepMention>,
    val amounts: List<StepAmount>,
    val durations: List<DetectedDuration>,
) {
    /**
     * The one food that the sentence of the [duration] cooks, as the step writes it: the "Nudeln" of "Die Nudeln 10 Minuten
     * kochen". Null if it names several, or if it goes on to something else before the time.
     */
    fun foodFor(duration: DetectedDuration): String? {
        val words = text.text
        val from = SentenceStart.findAll(words).lastOrNull { it.range.last < duration.start }?.let { it.range.last + 1 } ?: 0
        // "20 Minuten den Reis quellen lassen", but not the sugar of "45 Minuten backen und mit Puderzucker bestäuben".
        val next = Article.matchAt(words, duration.end)?.let { gap -> mentions.find { it.start == gap.range.last + 1 } }
        val named = mentions.filter { it.start >= from && it.end <= duration.start }.ifEmpty { listOfNotNull(next) }
        val first = named.distinctBy { it.ingredient }.singleOrNull() ?: return null
        // "Sweet potatoes" are two words in a row.
        val end =
            mentions
                .filter { it.ingredient == first.ingredient && it.start > first.start }
                .fold(first.end) { end, word -> if (words.substring(end, word.start).isBlank()) word.end else end }
        val isAside =
            With.containsMatchIn(words.substring(from, first.start)) ||
                NextThing.containsMatchIn(words.substring(end, maxOf(end, duration.start)))
        return words.substring(first.start, end).takeUnless { isAside }
    }

    private companion object {
        /** "ca. 10 Minuten" goes on, as no capital follows the full stop. */
        val SentenceStart = Regex("""[.!?;]\s+(?=\p{Lu})|\n+""")

        val Article = Regex("""\s+(?:(?:der|die|das|den|the)\s+)?""", RegexOption.IGNORE_CASE)

        /** The wine of "Mit Rotwein ablöschen und 2 Stunden schmoren" is not what cooks for two hours. */
        val With = Regex("""(?<!\p{L})(?:mit|with)(?:\s+[^\s,]+){0,3}\s+$""", RegexOption.IGNORE_CASE)

        /** Nor is the bacon of "Den Speck herausnehmen und die Soße 5 Minuten einkochen". */
        val NextThing =
            Regex("""(?:[,:]|\s(?:und|dann|and|then)\s).*(?<!\p{L})(?:der|die|das|den|alles|the)\s""", RegexOption.IGNORE_CASE)
    }
}

/** A step word that names one ingredient, which a tap ticks off. */
data class StepMention(val start: Int, val end: Int, val ingredient: Int)

/**
 * An amount for a step: [before], the measure of [line] and [then] replace the text from [start] until [end].
 * After a noun it stands in brackets and replaces nothing.
 */
data class StepAmount(
    val start: Int,
    val end: Int,
    val ingredient: Int,
    val line: IngredientLine,
    val then: String = " ",
    val before: String = "",
)

/**
 * The steps in [measures], each with the ingredients the recipe links to it, or else those it names.
 * With [amountsAt], the list's amounts at that scale go into the text.
 */
fun Recipe.shownSteps(measures: MeasureSystem, locale: Locale, amountsAt: Double?): List<ShownStep> {
    val foods = ListedFoods(ingredients, amountsAt ?: 1.0, measures, locale)
    val texts = steps.map { Markdown.parse(UnitSpacing.apply(StepMeasures.convert(it.text, measures, locale))) }
    val words = texts.map { StepWords(it.text, foods) }
    val linked =
        steps
            .map { step -> ingredients.indices.filter { ingredients[it].id in step.ingredientIds } }
            .takeIf { steps.any { it.ingredientIds.isNotEmpty() } }
    val uses = linked ?: words.uses(groupOfEach(ingredients))
    val amounts = amountsAt?.let { stepAmounts(words, linked, locale) }
    return steps.mapIndexed { index, step ->
        ShownStep(
            step = step,
            text = texts[index],
            uses = uses[index],
            mentions = words[index].mentions(uses[index]),
            amounts = amounts?.get(index).orEmpty(),
            durations = words[index].durations,
        )
    }
}

/** The number of the part each ingredient stands in, such as "Für die Creme". */
private fun groupOfEach(ingredients: List<Ingredient>): List<Int> =
    ingredients.runningFold(0) { group, it -> if (it.section.isNullOrBlank()) group else group + 1 }.drop(1)

/**
 * The ingredients each step names. If one stands in several parts of the list, as butter does for the dough and for the
 * cream, it is the one of the part the step takes most from, or else the one that no step took before.
 */
private fun List<StepWords>.uses(groups: List<Int>): List<List<Int>> {
    val taken = mutableSetOf<Int>()
    return map { step ->
        val named = step.named.values.map { foods -> foods.map { it.food.index }.distinct() }
        val shares = named.flatMap { foods -> foods.map(groups::get).distinct() }.groupingBy { it }.eachCount()
        val largest = shares.values.maxOrNull()
        named
            .flatMap { foods ->
                val near = foods.filter { shares[groups[it]] == largest }.ifEmpty { foods }
                val left = near.filterNot(taken::contains)
                if (near.distinctBy(groups::get).size > 1 && left.isNotEmpty()) left else near
            }.distinct()
            .sorted()
            .also(taken::addAll)
    }
}

/** Reads the steps of a recipe again only when something they show has changed, unlike its rating or a bookmark. */
class StepReader {
    private var last: Pair<List<Any?>, List<ShownStep>>? = null

    fun read(recipe: Recipe, measures: MeasureSystem, locale: Locale, amountsAt: Double?): List<ShownStep> {
        val shown = listOf(recipe.steps, recipe.ingredients, measures, locale, amountsAt)
        last?.let { (before, steps) -> if (shown == before) return steps }
        return recipe.shownSteps(measures, locale, amountsAt).also { last = shown to it }
    }
}

internal class StepWords(val text: String, foods: ListedFoods) {
    val words = FoodWords.of(text)
    val durations = DurationDetector.detect(text)

    val named: Map<FoodWord, List<NamedFood>> =
        words
            .associateWith { word ->
                val all = foods.namedBy(word)
                all.filter { sharesNeighbour(word, it) }.ifEmpty { all.filter { !it.isAttribute || isMeasured(word) } }
            }.filterValues { it.isNotEmpty() }

    /** "1 tbsp vegetable or sunflower oil" means an oil, "until golden brown" no sugar. */
    private fun isMeasured(attribute: FoodWord) = wordBefore(attribute.start)?.isUnit == true

    /** Whether the word before or after is the list's too, which tells "brown sugar" from "white sugar". */
    private fun sharesNeighbour(word: FoodWord, named: NamedFood): Boolean {
        val line = named.part.words
        val at = line.indexOf(named.name)
        val beside = listOf(line.getOrNull(at - 1) to wordBefore(word.start), line.getOrNull(at + 1) to wordAfter(word.end))
        return beside.any { (listed, said) -> listed != null && listed.stem == said?.stem && listed.key !in FoodWords.Joiners }
    }

    /**
     * A word for several foods names the one that the step [uses] or the one it names in full: "Vanillezucker", and "Butter"
     * rather than "Butter für die Form". Otherwise it names none, as a wrong tick is worse than none.
     */
    fun mentions(uses: List<Int>): List<StepMention> =
        named.mapNotNull { (word, matches) ->
            val foods = matches.map { it.food }.distinct()
            val likely = foods.filter { it.index in uses }.ifEmpty { foods }
            val inFull = likely.filter { it.wholeName == word.stem }
            val food = likely.singleOrNull() ?: inFull.singleOrNull() ?: inFull.singleOrNull { !it.hasPurpose }
            food?.let { StepMention(word.start, word.end, it.index) }
        }

    /** Only spaces may stand between, as a comma parts two foods. */
    fun wordBefore(position: Int): FoodWord? = lastSignBefore(position)?.let { last -> words.firstOrNull { it.end == last + 1 } }

    fun wordAfter(position: Int): FoodWord? = firstSignFrom(position)?.let { first -> words.firstOrNull { it.start == first } }

    fun lastSignBefore(position: Int): Int? = (position - 1 downTo 0).firstOrNull { text[it] !in Spaces }

    fun firstSignFrom(position: Int): Int? = (position until text.length).firstOrNull { text[it] !in Spaces }
}
