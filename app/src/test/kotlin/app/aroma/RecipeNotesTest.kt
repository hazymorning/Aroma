package app.aroma

import android.content.ClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ActivityScenario
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, qualifiers = "en-w360dp-h800dp-port")
class RecipeNotesTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Test
    fun `notes show four lines until opened and keep the full text for copying and editing`() {
        val recipeId =
            runBlocking {
                screen.container.recipes.add(
                    Recipe(
                        id = "",
                        name = "Tomato soup",
                        notes = listOf(RecipeNote("Timing", SHORT_NOTE), RecipeNote(LONG_TITLE, LONG_NOTE)),
                    ),
                )
            }

        withRecipe(recipeId, 1f) { activity ->
            checkNotes(activity)
            compose.onNodeWithWords("Show full note").performScrollTo().performClick()
            RuntimeEnvironment.setFontScale(0.35f)
            activity.recreate()
            scrollToNotes()

            val remeasured = layoutOf(NOTE_START)
            assertTrue("Expected the full note to fit in four lines, got ${remeasured.lineCount}", remeasured.lineCount <= 4)
            assertTrue(remeasured.visibleText().endsWith("Serve warm."))
            compose.onNodeWithWords("Collapse note").performScrollTo().performClick()
            compose.onAllNodes(hasWords("Show full note")).assertCountEquals(0)
        }
        withRecipe(recipeId, 1.3f) { activity ->
            checkNotes(activity)
            compose.onAllNodes(hasContentDescription("More options")).onLast().performClick()
            awaitNode(hasWords("Edit")).performClick()
            val field = awaitNode(androidx.compose.ui.test.hasText(LONG_NOTE) and SemanticsMatcher.keyIsDefined(SemanticsActions.SetText))
            val edited = LONG_NOTE.replace("Serve warm.", "Serve cold.")
            field.performScrollTo().performTextReplacement(edited)
            compose.onNodeWithWords("Save").performClick()

            scrollToNotes()
            compose.onAllNodes(hasWords("Copy note")).onLast().performScrollTo().performClick()
            assertClipboard(activity, edited)
        }
    }

    private fun withRecipe(recipeId: String, fontScale: Float, check: (ActivityScenario<MainActivity>) -> Unit) {
        RuntimeEnvironment.setFontScale(fontScale)
        ActivityScenario.launch<MainActivity>(LaunchRequest.Recipe(recipeId).intent(RuntimeEnvironment.getApplication())).use { activity ->
            scrollToNotes()
            check(activity)
        }
    }

    private fun checkNotes(activity: ActivityScenario<MainActivity>) {
        assertEquals(1, layoutOf(SHORT_NOTE).lineCount)
        val collapsed = layoutOf(NOTE_START)
        assertEquals(4, collapsed.lineCount)
        val preview = collapsed.visibleText()
        assertFalse(preview.contains("Serve warm."))
        assertTrue("Expected an ellipsis after the last word: $preview", preview.endsWith('…'))
        compose.onNodeWithWords(LONG_TITLE).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        compose.onAllNodes(hasWords("Show full note")).assertCountEquals(1)
        compose
            .onNodeWithWords("Show full note")
            .assert(hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performScrollTo()
            .performClick()

        val expanded = layoutOf(NOTE_START)
        assertTrue(expanded.lineCount > 4)
        val fullText = expanded.visibleText()
        assertTrue(fullText.endsWith("Serve warm."))
        assertTrue(fullText.startsWith(preview.dropLast(1)))
        assertFalse("The preview ends inside a word: $preview", fullText[preview.lastIndex].isLetterOrDigit())
        compose.onNodeWithWords("Collapse note").performScrollTo().performClick()
        assertEquals(preview, layoutOf(NOTE_START).visibleText())
        compose.onAllNodes(hasWords("Show full note")).assertCountEquals(1)
        compose.onAllNodes(hasWords("Copy note")).onLast().performScrollTo().performClick()
        assertClipboard(activity, LONG_NOTE)
    }

    private fun scrollToNotes() {
        val hasNotes =
            SemanticsMatcher("has the notes item") { node ->
                (node.config.getOrNull(SemanticsProperties.IndexForKey)?.invoke("notes") ?: -1) >= 0
            }
        awaitNode(hasScrollToKeyAction() and hasNotes).performScrollToKey("notes")
    }

    private fun awaitNode(matcher: SemanticsMatcher) =
        compose.onNode(matcher).also {
            compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        }

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithWords(text, substring = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun TextLayoutResult.visibleText() = layoutInput.text.text.take(getLineEnd(lineCount - 1, visibleEnd = true)).filterNot { it == '\u200B' || it == '\u2060' }

    private fun assertClipboard(activity: ActivityScenario<MainActivity>, text: String) {
        activity.onActivity {
            val clipboard = requireNotNull(it.getSystemService(ClipboardManager::class.java))
            assertEquals(text, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
    }

    private companion object {
        const val SHORT_NOTE = "Allow it to rest."
        const val LONG_TITLE = "Serving advice"
        const val NOTE_START = "For the best texture"
        const val LONG_NOTE =
            "$NOTE_START, stir slowly while the soup is hot and reduce the heat before adding the cream. " +
                "Taste before seasoning and keep some herbs to put on top just before you bring it to the table.\n\n**Serve warm.**"
    }
}
