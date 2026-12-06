package app.aroma.core.format

import app.aroma.core.model.Recipe
import java.util.Locale

/** A step word naming one ingredient, which a tap ticks off; [end] is exclusive. */
data class StepMention(val start: Int, val end: Int, val ingredient: Int)

/**
 * Ambiguous words resolve via the step's links if just one candidate is linked, else by full name ("Vanillezucker").
 * Otherwise they name nothing, as a wrong tick is worse than none.
 */
fun Recipe.stepMentions(steps: List<String>, locale: Locale): List<List<StepMention>> {
    val names = ingredients.map { StepLinks.nameWords(IngredientFormatter.format(it, 1.0, locale).toPlainText()) }
    val linked = linkedIngredients()
    // Whole names as one stem, "vanillezuck" for "Vanille-Zucker", to match a word naming all of it.
    val wholes = names.map { StepLinks.stem(it.joinToString("")) }
    return steps.mapIndexed { index, step ->
        StepLinks
            .mentions(names, step)
            .groupBy { it.range }
            .mapNotNull { (range, found) ->
                val candidates = found.map { it.ingredient }.distinct()
                val narrowed =
                    linked
                        ?.getOrNull(index)
                        ?.let { linkedHere ->
                            candidates.filter { it in linkedHere }
                        }?.takeIf { it.isNotEmpty() }
                val pool = narrowed ?: candidates
                val word = StepLinks.stem(step.substring(range).lowercase(Locale.ROOT))
                (pool.singleOrNull() ?: pool.filter { wholes[it] == word }.singleOrNull())
                    ?.let { StepMention(range.first, range.last + 1, it) }
            }
    }
}
