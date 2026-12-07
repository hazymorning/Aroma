package app.aroma

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With a keyboard, Ctrl and a number opens a tab, and Esc goes back as far as there is somewhere to go. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, qualifiers = "en-w1280dp-h800dp-land")
class KeyboardShortcutsTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Test
    fun `Ctrl and a number opens that tab, and Esc leaves a recipe but never closes Aroma`() {
        screen.addRecipe("Lentil soup")
        ActivityScenario.launch(MainActivity::class.java).use { app ->
            app.onActivity {
                it.onKeyShortcut(
                    KeyEvent.KEYCODE_2,
                    KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0, KeyEvent.META_CTRL_ON),
                )
            }
            shows(title("Recipes"))

            shows(reads("Lentil soup"))
            compose.onAllNodes(reads("Lentil soup")).onFirst().performClick()
            shows(reads("Start cooking"))

            app.onActivity { escape(it) }
            shows(title("Recipes"))

            // On a tab's first page there is no way back, and Esc leaves Aroma open.
            app.onActivity { activity ->
                escape(activity)
                assertFalse(activity.isFinishing)
            }
        }
    }

    private fun escape(activity: MainActivity) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
    }

    private fun shows(matcher: SemanticsMatcher) =
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }

    /** A page's title, set inside its heading. */
    private fun title(text: String) = reads(text) and hasAnyAncestor(isHeading())

    private fun reads(text: String) =
        SemanticsMatcher("reads '$text'") { node ->
            node.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .any { it.text.filterNot { char -> char in INVISIBLE } == text }
        }

    private companion object {
        const val WAIT_MILLIS = 5_000L
        const val INVISIBLE = "​⁠"
    }
}
