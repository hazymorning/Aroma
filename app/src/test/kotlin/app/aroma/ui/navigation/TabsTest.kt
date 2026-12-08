package app.aroma.ui.navigation

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import app.aroma.MainActivity
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A tab opened from another one starts at its top, as on Android; going back returns to where one was. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class TabsTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val tabs = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private val lists = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private val recipe = reads { it.startsWith("Rezept ") }

    @Test
    fun `the recipes start at the top when their tab is opened again, and back from a recipe they are where they were`() {
        repeat(RECIPES) { screen.addRecipe("Rezept $it") }

        ActivityScenario.launch(MainActivity::class.java).use {
            tab("Recipes")
            compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(recipe).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(lists).onFirst().performScrollToIndex(INTO_LIST)
            compose.waitForIdle()
            val read = scrolled()
            assertTrue(read > 0f)

            openRecipeInView()
            pressBack()
            compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(tabs).fetchSemanticsNodes().isNotEmpty() }
            compose.waitForIdle()
            assertEquals(read, scrolled(), 0f)

            tab("Home")
            tab("Recipes")
            assertEquals(0f, scrolled(), 0f)
        }
    }

    /** How far the page's list is scrolled. */
    private fun scrolled(): Float =
        compose
            .onAllNodes(lists)
            .onFirst()
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    /** Opens a recipe wholly in view above the tabs, and waits for its page, which has none. */
    private fun openRecipeInView() {
        val bar =
            compose
                .onAllNodes(tabs)
                .onFirst()
                .fetchSemanticsNode()
                .boundsInRoot
        val recipes = compose.onAllNodes(recipe)
        val inView = recipes.fetchSemanticsNodes().indexOfFirst { it.boundsInRoot.top >= 0f && it.boundsInRoot.bottom <= bar.top }
        recipes[inView].performClick()
        compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(tabs).fetchSemanticsNodes().isEmpty() }
    }

    /** Matches text as read, without the invisible marks where lines may break. */
    private fun reads(text: (String) -> Boolean) =
        SemanticsMatcher("reads") { node ->
            node.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .any { shown -> text(shown.text.filterNot { it in INVISIBLE }) }
        }

    private fun tab(label: String) {
        val matcher = tabs and reads { it == label }
        compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(matcher).onFirst().performClick()
        compose.waitForIdle()
    }

    private companion object {
        const val RECIPES = 40

        /** A row of the list well below its top. */
        const val INTO_LIST = 8
        const val WAIT_MILLIS = 5_000L
        const val INVISIBLE = "\u200B\u2060"
    }
}
