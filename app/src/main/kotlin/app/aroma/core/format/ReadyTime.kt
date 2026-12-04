package app.aroma.core.format

import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime

/**
 * How long a recipe takes all in, in minutes: its total time, or else preparation and cooking
 * together; null where it gives neither. A time written as text, such as "1 hour 20 minutes" or
 * "10–15 Min.", is read as the recipe's page reads it, and a span counts by its end.
 */
fun readyMinutes(total: RecipeTime?, prep: RecipeTime?, cook: RecipeTime?): Int? =
    total.minutes() ?: listOfNotNull(prep.minutes(), cook.minutes()).takeIf { it.isNotEmpty() }?.sum()

/** [readyMinutes] of this recipe. */
fun RecipeSummary.readyMinutes(): Int? = readyMinutes(totalTime, prepTime, cookTime)

/** Whether a recipe is ready in [minutes] or less; one without any time never is. */
fun RecipeSummary.isReadyWithin(minutes: Int): Boolean = readyMinutes()?.let { it <= minutes } == true

/**
 * The minutes a time written as text, such as "1:20 h" or "PT45M", stands for, as the recipe's
 * page reads it: a span by its end; null where the text names no time.
 */
fun readyMinutes(text: String): Int? = TimeText.read(text)?.let { time -> (time.upTo ?: time.minutes).takeIf { it > 0 } }

/** A time from what a recipe states: [minutes] where the text is one plain time, else the text as it is; null for none. */
fun recipeTime(text: String?): RecipeTime? {
    val written = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val read = TimeText.read(written) ?: return RecipeTime(text = written)
    return when {
        read.minutes == 0 && read.upTo == null -> null
        read.upTo == null && read.prefix.isEmpty() -> RecipeTime(minutes = read.minutes)
        else -> RecipeTime(text = written)
    }
}

private fun RecipeTime?.minutes(): Int? = this?.minutes?.takeIf { it > 0 } ?: this?.text?.let(::readyMinutes)
