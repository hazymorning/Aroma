package app.aroma.core.format

import java.text.Normalizer

/** Drops accents and umlaut dots, "Crème brûlée" to "Creme brulee", and spells out compatibility forms such as "ﬁ". */
fun String.withoutAccents(): String = Normalizer.normalize(this, Normalizer.Form.NFKD).replace(Marks, "")

private val Marks = Regex("""\p{Mn}+""")
