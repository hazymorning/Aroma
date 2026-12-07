package app.aroma.feature.recipe

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.unit.dp
import app.aroma.core.model.Ingredient
import app.aroma.core.model.IngredientFood
import app.aroma.core.model.Step
import app.aroma.onNodeWithWords
import app.aroma.testing.sampleRecipe
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.WindowLayout
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Turning a tablet changes the recipe between one column and two panes; the reader keeps their place. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w1280dp-h800dp")
class RecipeLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val recipe =
        sampleRecipe(
            name = "Beef braise",
            ingredients = listOf(Ingredient(id = "beef", quantity = 1.0, food = IngredientFood("beef", "beef"))),
            steps = (1..STEPS).map { Step(id = "step$it", text = stepText(it)) },
        )

    private var window by mutableStateOf(TWO_PANES)

    @Before
    fun show() {
        compose.setContent {
            AromaTheme {
                CompositionLocalProvider(LocalWindowLayout provides window) {
                    RecipeScreen(RecipeUiState(recipe = recipe, isLoading = false), RecipeActions())
                }
            }
        }
    }

    @Test
    fun `the step being read stays in view from two panes to one column and back`() {
        compose.onNode(hasScrollToKeyAction() and holdsKey("step$READ")).performScrollToKey("step$READ")
        compose.onNodeWithWords(stepText(READ)).assertIsDisplayed()

        window = WindowLayout.Phone
        compose.onNodeWithWords(stepText(READ)).assertIsDisplayed()

        window = TWO_PANES
        compose.onNodeWithWords(stepText(READ)).assertIsDisplayed()
    }

    @Test
    fun `a page at its top is still at its top in one column`() {
        window = WindowLayout.Phone
        // Without a photo, the back button leads the column, above the title.
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        compose.onNodeWithWords(recipe.name).assertIsDisplayed()
    }

    /** The list that holds [key]: with two panes, each pane has a list of its own. */
    private fun holdsKey(key: Any) =
        SemanticsMatcher("holds the key $key") { node -> (node.config.getOrNull(SemanticsProperties.IndexForKey)?.invoke(key) ?: -1) >= 0 }

    private fun stepText(number: Int) = "Step $number: stir, cover and let it simmer for another ten minutes."

    private companion object {
        const val STEPS = 12
        const val READ = 9
        val TWO_PANES = WindowLayout.of(1280.dp, 800.dp)
    }
}
