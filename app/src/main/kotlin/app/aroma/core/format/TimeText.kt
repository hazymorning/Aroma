package app.aroma.core.format

import kotlin.math.roundToInt

/** A time in whole minutes; [upTo] ends a span, and [prefix] keeps words such as "ca.". */
data class ReadTime(val minutes: Int, val upTo: Int? = null, val prefix: String = "")

/**
 * Reads ISO 8601 times from Mealie and schema.org ("PT1H20M") and free text from older servers and imports
 * ("10–15 Minuten", "ca. 2 Std.", "1:20 h"). Unreadable text gives null and stays as written.
 */
object TimeText {
    private const val WHOLE = """([0-9]{1,9})"""
    private const val NUMBER = "($AMOUNT)"
    private const val HOURS = """(?:h|hrs?|stdn?|stunden?|hours?)\.?"""
    private const val MINUTES = """(?:m|mins?|minute[ns]?)\.?"""
    private const val TO = """\s*(?:[-–—]|bis|to)\s*"""

    private val Prefix = Regex("""^(?:ca\.?|circa|etwa|ungefähr|rund|about|approximately|approx\.?|around|~)\s*""", RegexOption.IGNORE_CASE)
    private val Iso = Regex("""P(?:0Y)?(?:0M)?(?:${WHOLE}D)?(?:T(?:${NUMBER}H)?(?:${NUMBER}M)?(?:${NUMBER}S)?)?""", RegexOption.IGNORE_CASE)
    private val HoursAndMinutes = Regex("""$NUMBER\s*$HOURS\s*(?:und|and|,)?\s*$WHOLE\s*$MINUTES""", RegexOption.IGNORE_CASE)
    private val Clock = Regex("""$WHOLE:([0-5][0-9])\s*$HOURS""", RegexOption.IGNORE_CASE)
    private val Hours = Regex("""$NUMBER(?:$TO$NUMBER)?\s*$HOURS""", RegexOption.IGNORE_CASE)
    private val Minutes = Regex("""$WHOLE(?:(?:$TO$WHOLE)?\s*$MINUTES)?""", RegexOption.IGNORE_CASE)

    fun read(text: String): ReadTime? {
        val written = text.onOneLine()
        val prefix = Prefix.find(written)?.value.orEmpty()
        val time = time(written.removePrefix(prefix)) ?: return null
        return time.copy(prefix = prefix.trim()).takeIf { maxOf(time.minutes, time.upTo ?: 0) <= LONGEST }
    }

    private fun time(text: String): ReadTime? =
        Iso.matchEntire(text)?.let { sum(it, DAY, HOUR, MINUTE, 1) }
            ?: HoursAndMinutes.matchEntire(text)?.let { sum(it, HOUR, MINUTE) }
            ?: Clock.matchEntire(text)?.let { sum(it, HOUR, MINUTE) }
            ?: Hours.matchEntire(text)?.let { span(it, HOUR) }
            ?: Minutes.matchEntire(text)?.let { span(it, MINUTE) }

    private fun sum(match: MatchResult, vararg units: Int): ReadTime {
        val parts = match.groupValues.drop(1).map { LeadingQuantityParser.amount(it) ?: 0.0 }
        return ReadTime(minutes(parts.zip(units.asList(), Double::times).sum()))
    }

    private fun span(match: MatchResult, unit: Int): ReadTime? {
        val (from, upTo) = match.groupValues.drop(1).map { number -> LeadingQuantityParser.amount(number)?.let { minutes(it * unit) } }
        return from?.let { ReadTime(it, upTo) }
    }

    private fun minutes(seconds: Double): Int = (seconds / MINUTE).roundToInt()

    private const val MINUTE = 60
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    /** Ten years in minutes. Some recipes rest for months, but none this long, so the number is a mistake. */
    private const val LONGEST = 10 * 365 * 24 * 60
}
