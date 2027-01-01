package app.aroma.core.format

import app.aroma.core.model.RecipeTime

/** Total time, else prep plus cook. A span like "10–15 Min." counts by its end, and "über Nacht" has no minutes. */
fun readyMinutes(total: RecipeTime?, prep: RecipeTime?, cook: RecipeTime?): Int? =
    if (total != null && !total.isEmpty) {
        total.minutes()
    } else {
        listOfNotNull(prep.minutes(), cook.minutes()).takeIf { it.isNotEmpty() }?.sum()
    }

/** The time a recipe shows: its total, else prep plus cook where both are exact. */
fun totalTime(total: RecipeTime?, prep: RecipeTime?, cook: RecipeTime?): RecipeTime? {
    if (total != null && !total.isEmpty) return total
    val prepared = prep.exactMinutes() ?: return null
    val cooked = cook.exactMinutes() ?: return null
    return RecipeTime(minutes = prepared + cooked)
}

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

internal fun RecipeTime?.minutes(): Int? {
    val read = this?.text?.let(TimeText::read)
    return listOf(this?.minutes, read?.upTo ?: read?.minutes).firstOrNull { (it ?: 0) > 0 }
}

private fun RecipeTime?.exactMinutes(): Int? = this?.minutes?.takeIf { it > 0 } ?: recipeTime(this?.text)?.minutes
