package app.aroma.core.format

import kotlin.math.roundToInt

/** "1 hour and 15 minutes" is one duration. [upTo] ends a range like "10-15 min". */
data class DetectedDuration(
    val start: Int,
    val end: Int,
    val seconds: Int,
    val upTo: Int?,
)

object DurationDetector {
    private val Words: Map<String, Double> =
        mapOf(
            0.25 to listOf("viertel", "a quarter of an", "quarter of an"),
            0.5 to listOf("halbe", "halben", "halber", "half a", "half an", "a half of an"),
            0.75 to listOf("dreiviertel", "drei viertel", "3 viertel", "three quarters of an", "three-quarters of an"),
            1.0 to listOf("ein", "eine", "einer", "einen", "one", "a", "an"),
            1.5 to listOf("eineinhalb", "anderthalb"),
            2.0 to listOf("zwei", "two"),
            3.0 to listOf("drei", "three"),
            4.0 to listOf("vier", "four"),
            5.0 to listOf("fünf", "five"),
            6.0 to listOf("sechs", "six"),
            10.0 to listOf("zehn", "ten"),
            20.0 to listOf("zwanzig", "twenty"),
            30.0 to listOf("dreißig", "thirty"),
        ).flatMap { (value, words) -> words.map { it to value } }.toMap()

    /** Includes articles such as "a" and "eine", which count as 1. */
    val NumberWords: Set<String> = Words.keys

    private const val CLOCK = """$DIGIT{1,2}:[0-5]$DIGIT"""
    private val NUMBER = "$CLOCK|$AMOUNT|${NumberWords.joinToString("|")}"
    private const val UNIT = """stunden?|std\.?|hours?|hrs?\.?|h|minuten?|minutes|mins?\.?|sekunden?|sek\.?|seconds?|secs?\.?"""

    /** The number before the half hour of "Bake at 350 1/2 hour" is a temperature. */
    private const val NOT_A_TEMPERATURE = """(?!\d{3,}\s+\d+/)"""

    private val Single =
        Regex(
            """(?<![\p{L}\d]|\d:)$NOT_A_TEMPERATURE($NUMBER)\s*(?:(?:-|–|bis|to)\s*($NUMBER)\s*)?(?:of an\s+)?($UNIT)(?!\p{L})""" +
                """(?:\s+and (a half|a quarter|three quarters)(?!\p{L}))?""",
            RegexOption.IGNORE_CASE,
        )
    private val Joiner = Regex("""\s*(?:,|und|and)?\s*""", RegexOption.IGNORE_CASE)

    fun detect(text: String): List<DetectedDuration> {
        val spaced = text.withPlainSpaces()
        val found = mutableListOf<DetectedDuration>()
        Single.findAll(spaced).map(::duration).forEach { next ->
            val last = found.lastOrNull()
            if (last != null &&
                last.upTo == null &&
                next.upTo == null &&
                last.seconds > next.seconds &&
                Joiner.matches(spaced.substring(last.end, next.start))
            ) {
                found[found.lastIndex] = last.copy(end = next.end, seconds = last.seconds + next.seconds)
            } else {
                found += next
            }
        }
        return found.filter { it.seconds in SHORTEST..LONGEST }
    }

    private fun duration(match: MatchResult): DetectedDuration {
        val (from, to, unit, more) = match.destructured
        val seconds = seconds(from, unit) + if (more.isEmpty()) 0 else seconds("$more of an", unit)
        val upTo = if (to.isEmpty()) null else seconds(to, unit).takeIf { it > seconds }
        return DetectedDuration(match.range.first, match.range.last + 1, seconds, upTo)
    }

    /** "1:20 h" is 80 minutes, and "1:30 min" as well as "1:30 sec" is 90 seconds. */
    private fun seconds(number: String, unit: String): Int {
        val seconds =
            when {
                unit.startsWith("h", ignoreCase = true) || unit.startsWith("st", ignoreCase = true) -> 3600
                unit.startsWith("m", ignoreCase = true) || ':' in number -> 60
                else -> 1
            }
        return (value(number) * seconds).roundToInt()
    }

    private fun value(number: String): Double =
        if (':' in number) {
            number.substringBefore(':').toInt() + number.substringAfter(':').toInt() / 60.0
        } else {
            LeadingQuantityParser.amount(number) ?: Words[number.lowercase()] ?: 0.0
        }

    /** Not the "a second" of "Add a second layer". */
    private const val SHORTEST = 2
    private const val LONGEST = 48 * 3600
}
