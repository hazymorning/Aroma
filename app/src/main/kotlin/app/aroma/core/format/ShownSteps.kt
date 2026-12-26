package app.aroma.core.format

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
)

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
    val amounts = amountsAt?.let { stepAmounts(words, linked, locale) }
    return steps.mapIndexed { index, step ->
        ShownStep(
            step = step,
            text = texts[index],
            uses = linked?.get(index) ?: words[index].uses(),
            mentions = words[index].mentions(linked?.get(index).orEmpty()),
            amounts = amounts?.get(index).orEmpty(),
            durations = words[index].durations,
        )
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

    fun uses(): List<Int> =
        named.values
            .flatMap { foods -> foods.map { it.food.index } }
            .distinct()
            .sorted()

    /**
     * A word for several foods names the one that is [linked] to the step or the one it names in full: "Vanillezucker", and "Butter"
     * rather than "Butter für die Form". Otherwise it names none, as a wrong tick is worse than none.
     */
    fun mentions(linked: List<Int>): List<StepMention> =
        named.mapNotNull { (word, matches) ->
            val foods = matches.map { it.food }.distinct()
            val likely = foods.filter { it.index in linked }.ifEmpty { foods }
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
