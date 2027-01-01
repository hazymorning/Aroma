package app.aroma.screenshots

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performClick
import app.aroma.feature.recipe.RecipeActions
import app.aroma.feature.recipe.RecipeActionsMenu
import app.aroma.feature.recipes.RecipesActions
import app.aroma.feature.recipes.RecipesScreen
import app.aroma.feature.recipes.RecipesUiState
import app.aroma.onNodeWithWords
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner

@RunWith(ParameterizedRobolectricTestRunner::class)
class SheetMotionScreenshotTest(look: Look) : ScreenshotTest(look) {
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun sheetCloses() {
        show {
            var open by remember { mutableStateOf(true) }
            RecipesScreen(RecipesUiState(recipes = sample.recipes, isLoading = false), RecipesActions())
            if (open) {
                RecipeActionsMenu(
                    open = true,
                    recipe = sample.recipes[1],
                    anchor = null,
                    isFavorite = false,
                    actions = RecipeActions(),
                    onDismiss = { open = false },
                )
            }
        }
        composeRule.waitForIdle()
        captureScreenRoboImage(look.file("sheet_closing_0"))
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithWords("Teilen").performClick()
        shootFrames(64, 128, 192, 256, 320) { captureScreenRoboImage(look.file("sheet_closing_$it")) }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("de", dark = false), Look("de", dark = true))
    }
}
