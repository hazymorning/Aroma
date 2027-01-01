package app.aroma

import android.view.KeyEvent
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import app.aroma.core.model.FilingChoice
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowUiAutomation
import java.time.LocalDate
import kotlin.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class AppTourTest {
    @get:Rule(order = 0)
    val screen = ScreenTest()

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule(ComposeUiTestConfig(testTimeout = Duration.INFINITE))

    @Test
    fun `a tour of every tab, a recipe, cooking, Home and the settings ends with all data deleted, on Home as on a first launch`() = tour()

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
                steps = listOf("Die Linsen weich kochen.", "Mit Essig abschmecken."),
            )
        repeat(40) { screen.addRecipe("Rezept $it", totalTime = if (it % 2 == 0) "25 min" else "1 h") }
        runBlocking { screen.container.cookbooks.create("Suppen", "", FilingChoice(categoryIds = soup.categories.map { it.id })) }
        screen.plan(LocalDate.now(), soup)
        screen.addList("Wocheneinkauf", "Milch", "Eier")

        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            tap("Get started")
            tap("Recipes")
            scrollTo(hasContentDescription("Suppen, 1 recipe") or hasWords("Suppen"))
            scrollTo(hasContentDescription("Filter"))
            tap(hasContentDescription("Filter"))
            tap("Quick")
            pressBack()
            repeat(2) { compose.onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp(startY = centerY) } }

            tap("Home")
            tap(hasContentDescription("Linsensuppe"))
            tap(hasContentDescription("More options"))
            tap("Pin to Home")
            tap("New list")
            compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("Favorites")
            tap(hasWords("Pin") and hasAnyAncestor(isDialog()))
            shows("Favorites")
            pressBack()
            gone("New list")
            tap("Start cooking")
            tap("Next")
            tap(hasContentDescription("Leave cook mode"))
            shows("Keep cooking")
            tap(hasContentDescription("Back"))
            tap(hasContentDescription("Stop cooking"))
            tap("Undo")
            tap("Step 2 of 2")
            shows("Mit Essig abschmecken.")
            tap(hasContentDescription("Leave cook mode"))

            tap(hasContentDescription("Settings"))
            tap(hasWords("Customize Home") and hasClickAction())
            gone("Delete all data")
            compose.scrollToEnd()
            tap("Add section")
            activity.recreate()
            tap("Cookbook")
            tap("Suppen")
            gone("New cookbook")
            tap("Done")
            gone("Add section")
            scrollTo("Suppen")
            scrollTo("Favorites")

            tap("Meal plan")
            shows("Linsensuppe")
            tap("Shopping")
            shows("Milch")

            tap("Home")
            tap(hasContentDescription("Settings"))
            tap("Delete all data")
            tap(hasWords("Delete") and hasAnyAncestor(isDialog()))
            shows("Your first recipe")
            gone("Step 2 of 2")
        }
    }

    private fun tap(text: String) = tap(hasWords(text))

    private fun tap(matcher: SemanticsMatcher) {
        shows(matcher)
        val node = compose.onAllNodes(matcher).onFirst()
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun shows(text: String) = shows(hasWords(text))

    private fun shows(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, WAIT_MILLIS)

    private fun gone(text: String) = compose.waitUntilDoesNotExist(hasWords(text), WAIT_MILLIS)

    private fun scrollTo(text: String) = scrollTo(hasWords(text))

    private fun scrollTo(matcher: SemanticsMatcher) =
        compose.waitUntil(WAIT_MILLIS) {
            compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() ||
                runCatching { compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(matcher) }.isSuccess
        }

    private fun pressBack() =
        compose.runOnIdle {
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
                ShadowUiAutomation.injectInputEvent(KeyEvent(action, KeyEvent.KEYCODE_BACK))
            }
        }

    private companion object {
        const val WAIT_MILLIS = 30_000L
    }
}
