package app.aroma.core.format

import kotlin.math.pow

/**
 * Quantity found at the start of free text such as "2 1/2 EL Olivenöl", "3-4 Kartoffeln" or "2 bis 3 EL Öl".
 * An ingredient kept as a line of text, as a text, a page or Mealie may give one, still starts with its
 * amount; this makes it scalable anyway.
 */
data class LeadingQuantity(val value: Double, val upper: Double?, val rest: String)

object LeadingQuantityParser {
    private val rangeWords = listOf("bis", "to")

    fun parse(text: String): LeadingQuantity? {
        val reader = Reader(text)
        reader.skipSpaces()
        val value = reader.readAmount() ?: return null
        val afterValue = reader.position
        reader.skipSpaces()
        var upper: Double? = null
        if (reader.skipRangeSign()) {
            reader.skipSpaces()
            upper = reader.readAmount()
            if (upper == null || upper <= value) {
                upper = null
                reader.position = afterValue
            }
        } else {
            reader.position = afterValue
        }
        val rest = text.substring(reader.position).trim()
        if (rest.isEmpty() || rest.first() == '.' || rest.first() == ')') return null
        return LeadingQuantity(value, upper, rest)
    }

    /** The amount that is all of [text], such as "1 1/2", "½" or "2,5". */
    fun amount(text: String): Double? {
        val reader = Reader(text.trim())
        return reader.readAmount()?.takeIf { reader.position == reader.text.length }
    }

    private class Reader(val text: String) {
        var position = 0

        fun peek(): Char? = text.getOrNull(position)

        fun advance() {
            position++
        }

        fun skipSpaces() {
            while (peek()?.isWhitespace() == true) position++
        }

        /** Skips what joins the ends of a range: a dash, or "bis" or "to" before a space. Only a second amount after it makes one. */
        fun skipRangeSign(): Boolean {
            if (peek() == '-' || peek() == '–') {
                advance()
                return true
            }
            val word = rangeWords.firstOrNull { text.startsWith("$it ", position, ignoreCase = true) } ?: return false
            position += word.length
            return true
        }

        /** Reads "1", "1.5", "1,5", "1/2", "½", "1 1/2" or "1½". */
        fun readAmount(): Double? {
            val start = position
            peek()?.let { glyph ->
                GLYPH_VALUES[glyph]?.let {
                    advance()
                    return it
                }
            }
            val whole = readDigits() ?: return null
            if (peek() == '/') {
                val slash = position
                advance()
                val denominator = readDigits()
                if (denominator != null && denominator.toInt() != 0) return whole.toDouble() / denominator.toDouble()
                position = slash
                return whole.toDouble()
            }
            if ((peek() == '.' || peek() == ',') && text.getOrNull(position + 1)?.isDigit() == true) {
                advance()
                val start = position
                val decimals = readDigits() ?: return null
                // Counting the digits keeps the zero of "1.05".
                return whole + decimals / 10.0.pow(position - start)
            }
            val afterWhole = position
            skipSpaces()
            GLYPH_VALUES[peek() ?: ' ']?.let {
                advance()
                return whole.toDouble() + it
            }
            val numerator = readDigits()
            if (numerator != null && peek() == '/') {
                advance()
                val denominator = readDigits()
                if (denominator != null && denominator.toInt() != 0 && numerator.toInt() < denominator.toInt()) {
                    return whole.toDouble() + numerator.toDouble() / denominator.toDouble()
                }
            }
            position = afterWhole
            return if (position > start) whole.toDouble() else null
        }

        private fun readDigits(): Long? {
            val start = position
            while (peek()?.isDigit() == true) position++
            if (position == start || position - start > 9) {
                position = start
                return null
            }
            return text.substring(start, position).toLong()
        }
    }
}
