package app.aroma.core.format

/** Not the bold digits of posts ("𝟮𝟬𝟬"), which are two chars each. */
internal const val DIGIT = """[\p{Nd}&&[\u0000-\uFFFF]]"""
private const val NUMBER = """$DIGIT{1,9}(?!\p{Nd})"""
private const val FRACTION = """(?:$NUMBER[/⁄]$NUMBER|[½⅓⅔¼¾⅛⅜⅝⅞⅕⅖⅗⅘⅙⅚])"""
private const val SPACE = """[\s\p{Z}]"""
private const val RANGE_SIGN = """$SPACE*(?:[-–]|bis |to |oder |or )$SPACE*"""
private const val AND = """$SPACE+(?:and|und|&)$SPACE+"""

/** An amount in a recipe: "1", "1.5", "1,5", "1/2", "½", "1 1/2", "1-1/2", "1 and 1/2" or "1½". "0-1/2" is a range. */
internal const val AMOUNT = """(?:(?:(?!0[-–])$NUMBER(?:$AND|$SPACE*|[-–]))?$FRACTION|$NUMBER(?:[.,]$DIGIT+)?)"""

/** What servings are called behind their number: "4 Portionen", "4 Pers.", "serves 4 people". */
internal const val SERVINGS = "portion|portionen|person|personen|pers|serving|servings|persons|people"

/** The amount leading free text such as "2 1/2 EL Olivenöl" or "3-4 Kartoffeln", so unparsed ingredients still scale. */
data class LeadingQuantity(val value: Double, val upTo: Double?, val rest: String)

object LeadingQuantityParser {
    private val Amount = Regex(AMOUNT)
    private val Part = Regex("""[$DIGIT.,/⁄]+|\p{No}""")
    private val RangeSign = Regex(RANGE_SIGN, RegexOption.IGNORE_CASE)

    /** "1.000 g" are a thousand, as only kilograms and litres are given to three places. */
    private val Thousands =
        Regex(
            """([1-9]$DIGIT{0,2})[.,'’]($DIGIT{3})(?=(?:$RANGE_SIGN$AMOUNT)?$SPACE*(?:gr?|gramm|grams?|ml)(?!\p{L}))""",
            RegexOption.IGNORE_CASE,
        )

    /** The numbers of "1. Mehl" and "2) Zucker" only count the lines, and those of "6er-Pack Eier" and "2-inch piece" belong to a word. */
    private val NoAmount = Regex("""[.)]|er(?!\p{L})|-(?=\p{L})""")

    fun parse(text: String): LeadingQuantity? = read(text)?.takeUnless { it.rest.isEmpty() || NoAmount.matchesAt(it.rest, 0) }

    fun amount(text: String): Double? = read(text)?.takeIf { it.upTo == null && it.rest.isEmpty() }?.value

    internal fun read(text: String): LeadingQuantity? {
        val from = first(text.trim()) ?: return null
        val sign = RangeSign.matchAt(from.rest, 0)?.value
        val upTo = sign?.let { first(from.rest.removePrefix(it)) }?.takeIf { it.value > from.value }
        return LeadingQuantity(from.value, upTo?.value, (upTo ?: from).rest.trim())
    }

    /** "2 400/240 g Dosen" are two cans, so what follows a whole number only counts if it is less than one. */
    private fun first(text: String): LeadingQuantity? {
        Thousands.matchAt(text, 0)?.let {
            val (thousands, rest) = it.destructured
            return LeadingQuantity(decimal(thousands + rest), null, text.substring(it.range.last + 1))
        }
        val written = Amount.matchAt(text, 0)?.value ?: return null
        val whole = written.takeWhile(Char::isDigit)
        val amount = if (value(written) < value(whole) + 1) written else whole
        return LeadingQuantity(value(amount), null, text.substring(amount.length))
    }

    private fun value(amount: String): Double = Part.findAll(amount).sumOf { GlyphValues[it.value.first()] ?: number(it.value) }

    private fun number(written: String): Double = written.split('/', '⁄').map(::decimal).reduce(Double::div)

    private fun decimal(written: String): Double =
        written.map { if (it.isDigit()) it.digitToInt().digitToChar() else '.' }.joinToString("").toDouble()
}
