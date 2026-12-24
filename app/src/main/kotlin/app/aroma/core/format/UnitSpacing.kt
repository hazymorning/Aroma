package app.aroma.core.format

const val NO_BREAK_SPACE = '\u00A0'
const val NARROW_NO_BREAK_SPACE = '\u202F'

/** Between two facts, as in "25 min · 4 servings". */
const val SEPARATOR = "$NO_BREAK_SPACE· "

internal val Spaces = setOf(' ', '\t', NO_BREAK_SPACE, NARROW_NO_BREAK_SPACE)

internal fun String.withPlainSpaces(): String = replace(NO_BREAK_SPACE, ' ').replace(NARROW_NO_BREAK_SPACE, ' ')

/** Joins a number and its unit with a narrow no-break space, so they never split across lines. */
object UnitSpacing {
    private val Units =
        words(
            """
            g kg mg ml cl dl l EL TL Msp Prise Prisen °C °F cm mm Stück Scheiben Zehen Bund Dose Dosen Pck Päckchen Tasse Tassen
            Min Minute Minuten Std Stunde Stunden Sek Sekunden
            tbsp tsp cup cups oz lb lbs min mins minute minutes hour hours hr hrs second seconds sec secs
            """,
        )

    private val Between = Regex("""(?<=\d)[ $NO_BREAK_SPACE](?=(?:${Units.joinToString("|")})(?![\p{L}\p{N}]))""")

    fun apply(text: String): String = text.replace(Between, NARROW_NO_BREAK_SPACE.toString())
}
