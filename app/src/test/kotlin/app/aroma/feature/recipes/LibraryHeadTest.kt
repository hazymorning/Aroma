package app.aroma.feature.recipes

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import app.aroma.MainActivity
import app.aroma.core.model.FilingChoice
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The library's head leads to its cookbooks and to the recipes saved, each a page of its own. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class LibraryHeadTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    private val tabs = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test
    fun `the head opens the cookbooks and the saved recipes`() {
        val soup = screen.addRecipe("Linsensuppe", categories = listOf("Suppen"))
        screen.addRecipe("Apfelkuchen")
        runBlocking {
            screen.container.cookbooks.create("Suppenbuch", "", FilingChoice(categoryIds = soup.categories.map { it.id }))
            screen.container.recipes.setFavorite(soup.id, true)
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            tab("Recipes")
            open("Cookbooks")
            await(reads("Suppenbuch"))
            assertTrue(compose.onAllNodes(reads("Apfelkuchen")).fetchSemanticsNodes().isEmpty())

            pressBack()
            tab("Recipes")
            open("Saved recipes")
            await(reads("Linsensuppe"))
            assertTrue(compose.onAllNodes(reads("Apfelkuchen")).fetchSemanticsNodes().isEmpty())
        }
    }

    /** Taps the head's button named [label] and waits for its page, which has no tabs. */
    private fun open(label: String) {
        await(hasContentDescription(label))
        compose.onAllNodes(hasContentDescription(label)).onFirst().performClick()
        compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(tabs).fetchSemanticsNodes().isEmpty() }
    }

    private fun tab(label: String) {
        val matcher = tabs and reads(label)
        await(matcher)
        compose.onAllNodes(matcher).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun await(matcher: SemanticsMatcher) {
        compose.waitUntil(WAIT_MILLIS) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    /** Matches [text] as read, without the invisible marks where lines may break. */
    private fun reads(text: String) =
        SemanticsMatcher("reads $text") { node ->
            node.config
                .getOrNull(SemanticsProperties.Text)
                .orEmpty()
                .any { shown -> shown.text.filterNot { it in INVISIBLE } == text }
        }

    private companion object {
        const val WAIT_MILLIS = 5_000L
        const val INVISIBLE = "​⁠"
    }
}
