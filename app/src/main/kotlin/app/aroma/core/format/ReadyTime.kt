package app.aroma.core.format

import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime

/** Total time, else prep plus cook; text times like "10–15 Min." count by the end of the span. */
fun readyMinutes(total: RecipeTime?, prep: RecipeTime?, cook: RecipeTime?): Int? =
    total.minutes() ?: listOfNotNull(prep.minutes(), cook.minutes()).takeIf { it.isNotEmpty() }?.sum()

fun RecipeSummary.readyMinutes(): Int? = readyMinutes(totalTime, prepTime, cookTime)

/** False for recipes without any time. */
fun RecipeSummary.isReadyWithin(minutes: Int): Boolean = readyMinutes()?.let { it <= minutes } == true

/** Reads text like "1:20 h" or "PT45M"; a span counts by its end. */
fun readyMinutes(text: String): Int? = TimeText.read(text)?.let { time -> (time.upTo ?: time.minutes).takeIf { it > 0 } }

/** Plain times become minutes; spans and prefixed times like "ca. 1 Std." keep their text. */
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
