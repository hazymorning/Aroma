package app.aroma.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.unit.IntRect
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Step
import app.aroma.feature.cook.CookActions
import app.aroma.feature.cook.CookScreen
import app.aroma.feature.cook.CookUiState
import app.aroma.onNodeWithWords
import app.aroma.testing.sampleRecipe
import app.aroma.ui.components.PillField
import app.aroma.ui.components.RecipeCard
import app.aroma.ui.theme.AromaTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Aroma can be used without touch: keys turn cook mode's steps and clear a field, and a right click opens menus. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-w1280dp-h800dp")
class KeyboardAndMouseTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the arrow keys turn cook mode's steps`() {
        val recipe = sampleRecipe(steps = listOf(Step(id = "1", text = "Boil the water."), Step(id = "2", text = "Add the pasta.")))
        compose.setContent { AromaTheme { CookScreen(CookUiState(recipe = recipe, isLoading = false), CookActions()) } }
        compose.onNodeWithWords("Boil the water.").assertIsDisplayed()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithWords("Add the pasta.").assertIsDisplayed()

        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithWords("Boil the water.").assertIsDisplayed()
    }

    @Test
    fun `Esc clears a field before it goes back`() {
        var text by mutableStateOf("pasta")
        compose.setContent { AromaTheme { PillField(value = text, onValueChange = { text = it }, placeholder = "Search recipes") } }
        val field = compose.onNode(hasSetTextAction())
        field.requestFocus()

        field.performKeyInput { pressKey(Key.Escape) }

        assertEquals("", text)
    }

    @Test
    fun `a right click on a recipe opens its menu at the pointer, not the recipe`() {
        var menuAt: IntRect? = null
        var opened = false
        compose.setContent {
            AromaTheme {
                RecipeCard(
                    recipe = RecipeSummary(id = "soup", name = "Lentil soup"),
                    onClick = { opened = true },
                    onLongClick = { menuAt = it },
                )
            }
        }

        compose.onNodeWithWords("Lentil soup").performMouseInput { rightClick(center) }

        assertNotNull(menuAt)
        assertFalse(opened)
    }
}
