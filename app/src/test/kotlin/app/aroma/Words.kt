package app.aroma

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString

fun hasWords(text: String, substring: Boolean = false): SemanticsMatcher =
    SemanticsMatcher("has words '$text'") { node ->
        val shown = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        shown.any { if (substring) text in it.asRead() else text == it.asRead() }
    }

/** Without the marks that say where a long word may break. */
private fun AnnotatedString.asRead(): String = text.filterNot { it == '\u200B' || it == '\u2060' }

fun SemanticsNodeInteractionsProvider.onNodeWithWords(text: String, substring: Boolean = false, useUnmergedTree: Boolean = false): SemanticsNodeInteraction =
    onNode(hasWords(text, substring), useUnmergedTree)

fun SemanticsNodeInteractionsProvider.scrollToEnd() {
    onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
}
