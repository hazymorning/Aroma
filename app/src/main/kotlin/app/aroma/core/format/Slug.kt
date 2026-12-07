package app.aroma.core.format

import java.text.Normalizer
import java.util.Locale

/** [text] in lowercase ASCII letters and digits joined by hyphens, as Mealie makes its slugs: "Crème brûlée" is "creme-brulee". */
fun slug(text: String): String =
    Normalizer
        .normalize(text.lowercase(Locale.ROOT).replace("ß", "ss"), Normalizer.Form.NFKD)
        .replace(Marks, "")
        .replace(NotInSlug, "-")
        .trim('-')

private val Marks = Regex("""\p{Mn}+""")
private val NotInSlug = Regex("""[^a-z0-9]+""")
