package app.aroma.core.format

/** A yield like "ca. 24 Stück" or "4–6 Portionen"; [quantity] is null when Mealie keeps the count apart. */
data class YieldText(
    val prefix: String,
    val quantity: Double?,
    val upTo: Double?,
    val unit: String,
) {
    companion object {
        private val Counted = Regex("""^(.*?)(\d+(?:[.,]\d+)?)(?:\s*[–-]\s*(\d+(?:[.,]\d+)?))?\s*(.*)$""")

        fun parse(text: String?): YieldText? {
            val trimmed = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val match = Counted.matchEntire(trimmed) ?: return YieldText("", null, null, trimmed)
            val (prefix, from, to, unit) = match.destructured
            return YieldText(
                prefix = prefix.trim(),
                quantity = from.number(),
                upTo = to.takeIf { it.isNotEmpty() }?.number(),
                unit = unit.trim(),
            )
        }

        private fun String.number(): Double? = replace(',', '.').toDoubleOrNull()
    }
}
