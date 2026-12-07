package app.aroma.core.format

const val NO_BREAK_SPACE = '\u00A0'
const val NARROW_NO_BREAK_SPACE = '\u202F'

/**
 * Joins a number and its unit with a narrow no-break space so they never split across lines.
 * The length stays the same, so offsets found in the text stay valid.
 */
object UnitSpacing {
    private val Units =
        listOf(
            "g",
            "kg",
            "mg",
            "ml",
            "cl",
            "dl",
            "l",
            "EL",
            "TL",
            "Msp.",
            "Msp",
            "Prise",
            "Prisen",
            "Min.",
            "Min",
            "Minute",
            "Minuten",
            "Std.",
            "Std",
            "Stunde",
            "Stunden",
            "Sek.",
            "Sekunden",
            "°C",
            "°F",
            "cm",
            "mm",
            "Stück",
            "Scheiben",
            "Zehen",
            "Bund",
            "Dose",
            "Dosen",
            "Pck.",
            "Päckchen",
            "Tasse",
            "Tassen",
            "tbsp",
            "tsp",
            "cup",
            "cups",
            "oz",
            "lb",
            "lbs",
            "min",
            "mins",
            "minute",
            "minutes",
            "hour",
            "hours",
            "hr",
            "hrs",
            "second",
            "seconds",
            "sec",
            "secs",
        )

    private val Between =
        Units
            .sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }
            .let { units -> Regex("""(?<=\d)[ $NO_BREAK_SPACE](?=(?:$units)(?![\p{L}\p{N}]))""") }

    fun apply(text: String): String = text.replace(Between, NARROW_NO_BREAK_SPACE.toString())
}
