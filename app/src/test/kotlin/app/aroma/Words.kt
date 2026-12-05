package app.aroma

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider

/** Strips the zero-width spaces and word joiners that `breakable` adds for line breaking. */
fun String.asRead(): String = filterNot { it == '​' || it == '⁠' }

/** Like `hasText`, but compares [asRead] text. */
fun hasWords(text: String, substring: Boolean = false): SemanticsMatcher =
    SemanticsMatcher("has words '$text'") { node ->
        val shown =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty() +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText))
        shown.any { if (substring) it.text.asRead().contains(text) else it.text.asRead() == text }
    }

/** Like `onNodeWithText`, but compares [asRead] text. */
fun SemanticsNodeInteractionsProvider.onNodeWithWords(
    text: String,
    substring: Boolean = false,
    useUnmergedTree: Boolean = false,
): SemanticsNodeInteraction = onNode(hasWords(text, substring), useUnmergedTree)
