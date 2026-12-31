package app.aroma.core.format

const val NO_BREAK_SPACE = '\u00A0'
const val NARROW_NO_BREAK_SPACE = '\u202F'

/** Between two facts, as in "25 min · 4 servings". */
const val SEPARATOR = "$NO_BREAK_SPACE$NARROW_NO_BREAK_SPACE·$NARROW_NO_BREAK_SPACE "

internal val Spaces = setOf(' ', '\t', NO_BREAK_SPACE, NARROW_NO_BREAK_SPACE)

internal fun String.withPlainSpaces(): String = replace(NO_BREAK_SPACE, ' ').replace(NARROW_NO_BREAK_SPACE, ' ')

/** Keeps a number and its unit on one line: close together before a sign such as "g", a whole space apart before a word such as "Bund". */
object UnitSpacing {
    private val Signs = words("g kg mg ml cl dl l EL TL °C °F cm mm tbsp tsp oz lb lbs h s kcal kJ %")
    private val Words =
        words(
            """
            Msp Prise Prisen Stück Scheibe Scheiben Zehe Zehen Stange Stangen Zweig Zweige Würfel Bund Dose Dosen Glas Gläser
            Becher Packung Packungen Pck Päckchen Tasse Tassen Flasche Flaschen Knolle Knollen Kopf Köpfe Tüte Tüten Beutel
            Netz Netze Rolle Rollen Tafel Tafeln Tube Tuben Kugel Kugeln
            Min Minute Minuten Std Stunde Stunden Sek Sekunden
            cup cups slice slices clove cloves sprig sprigs bunch bunches pinch pinches can cans package packages packet packets
            bottle bottles bag bags jar jars head heads bar bars tin tins tube tubes stick sticks
            min mins minute minutes hour hours hr hrs second seconds sec secs
            """,
        )

    private val Between = Regex("""(?<=\d)[ $NO_BREAK_SPACE](?=(${(Signs + Words).joinToString("|")})(?![\p{L}\p{N}]))""")

    fun apply(text: String): String = text.replace(Between) { before(it.groupValues[1]).toString() }

    fun join(amount: String, unit: String): String = "$amount${before(unit)}$unit"

    private fun before(unit: String): Char = if (unit in Signs) NARROW_NO_BREAK_SPACE else NO_BREAK_SPACE
}
