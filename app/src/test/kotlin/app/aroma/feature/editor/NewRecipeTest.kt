package app.aroma.feature.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Recipe
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class NewRecipeTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `a new recipe is stored once it is saved, with what was written before Android closed Aroma`() {
        val saved = SavedStateHandle()
        editor(saved).update { it.copy(description = "Von Oma") }
        assertNull(stored())

        editor(saved).save()

        until { stored() != null }
        assertEquals("Linsensuppe" to "Von Oma", stored()?.run { name to description })
    }

    private fun editor(saved: SavedStateHandle): EditorViewModel {
        val editor =
            with(screen.container) {
                EditorViewModel("soup", "Linsensuppe", recipes, organizers, photos, documents, Locale.GERMANY, saved)
            }
        editor.viewModelScope.launch { editor.state.collect {} }
        until { !editor.state.value.isLoading }
        return editor
    }

    private fun stored(): Recipe? = runBlocking { screen.container.recipes.get("soup") }
}
