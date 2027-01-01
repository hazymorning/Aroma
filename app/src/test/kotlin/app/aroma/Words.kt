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

fun hasWords(text: String, substring: Boolean = false): SemanticsMatcher =
    SemanticsMatcher("has words '$text'") { node ->
        val shown = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        shown.any { if (substring) text.asRead() in it.text.asRead() else text.asRead() == it.text.asRead() }
    }

private fun String.asRead(): String = replace('\u00A0', ' ')

fun SemanticsNodeInteractionsProvider.onNodeWithWords(text: String, substring: Boolean = false): SemanticsNodeInteraction =
    onNode(hasWords(text, substring))

fun SemanticsNodeInteractionsProvider.scrollToEnd() {
    onAllNodes(hasScrollAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
}
