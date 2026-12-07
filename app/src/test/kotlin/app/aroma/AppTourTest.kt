package app.aroma

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.pressBack
import app.aroma.core.model.FilingChoice
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** End-to-end tour: every tab, a recipe and cooking it, the settings, deleting all data. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class AppTourTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Test
    fun `a tour of every tab, a recipe, cooking and the settings ends with all data deleted, on Home as on a first launch`() = tour()

    /** With the tabs at the side, the recipe and cook mode in two panes, the collections beside the library and the whole week. */
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `the same tour runs in a tablet's window held sideways`() = tour()

    private fun tour() {
        val soup =
            screen.addRecipe(
                "Linsensuppe",
                totalTime = "20 min",
                categories = listOf("Abendessen"),
                ingredients = listOf("200 g rote Linsen"),
                steps = listOf("Die Linsen weich kochen."),
            )
        repeat(RECIPES) { screen.addRecipe("Rezept $it", totalTime = if (it % 2 == 0) "25 min" else "1 h") }
        runBlocking { screen.container.cookbooks.create("Suppen", "", FilingChoice(categoryIds = soup.categories.map { it.id })) }
        screen.plan(LocalDate.now(), soup)
        screen.addList("Wocheneinkauf", "Milch", "Eier")

        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Recipes")
            // Cookbooks head the library while no filter is set.
            shows(reads("Suppen"))
            tap(hasContentDescription("Filter"))
            tap("Quick")
            pressBack()
            repeat(2) { compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() } }

            tap("Home")
            tap(hasContentDescription("Linsensuppe"))
            tap("Start cooking")
            tap(hasContentDescription("Leave cooking mode"))
            tap(hasContentDescription("Back"))

            tap("Meal plan")
            shows(reads("Linsensuppe"))
            tap("Shopping")
            shows(reads("Milch"))

            tap("Home")
            tap(hasContentDescription("Settings"))
            tap("Delete all data")
            tap(reads("Delete") and hasAnyAncestor(isDialog()))
            shows(reads("Your first recipe"))
        }
    }

    private fun tap(text: String) = tap(reads(text))

    private fun tap(matcher: SemanticsMatcher) {
        shows(matcher)
        val node = compose.onAllNodes(matcher).onFirst()
        // performScrollTo fails outside a scrollable container, where the node is already in view.
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun shows(matcher: SemanticsMatcher) =
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }

    /** Matches text as read, ignoring the invisible line-break marks. */
    private fun reads(text: String) =
        SemanticsMatcher("reads '$text'") { node ->
            val shown = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
            shown.any { it.text.filterNot { char -> char in INVISIBLE } == text }
        }

    private companion object {
        const val RECIPES = 40
        const val WAIT_MILLIS = 5_000L
        const val INVISIBLE = "​⁠"
    }
}
