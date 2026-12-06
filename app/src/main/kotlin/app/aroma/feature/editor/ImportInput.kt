package app.aroma.feature.editor

/**
 * The add field's first web [link], recipe [text], or both.
 * Apps share links with a title or caption, so text beside a link counts only when it is longer than that.
 */
data class ImportInput(val link: String?, val text: String) {
    companion object {
        fun of(input: String): ImportInput {
            val link = findLink(input) ?: return ImportInput(null, input.trim())
            val rest = input.replaceFirst(link, "").trim()
            val isRecipe = rest.lines().count(String::isNotBlank) > 1 || rest.length > TITLE_LENGTH
            return ImportInput(link, if (isRecipe) rest else "")
        }
    }
}

/** First web link in [text], minus any trailing sentence punctuation. */
internal fun findLink(text: String): String? = WebLink.find(text)?.value?.trimEnd('.', ',', ')', '!', '?', '"', '”')

private val WebLink = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

/** Longest title or caption, such as "Look at this recipe", that apps share alongside a link. */
private const val TITLE_LENGTH = 100
