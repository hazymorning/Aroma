package app.aroma.feature.editor

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.RecipeQuery
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.testServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class AddRecipeViewModelTest {
    @get:Rule
    val app = ScreenTest()

    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<AddRecipeViewModel>()

    /** The time the test's clock shows, in milliseconds. */
    private val now = 1_800_000_000_000L

    @After
    fun tearDown() {
        // What the screens started would otherwise go on in the next test.
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
    }

    @Test
    fun `a shared web link is imported at once, to its recipe, and not again when Android brings the screen back`() {
        val page =
            testServer {
                MockResponse
                    .Builder()
                    .addHeader("Content-Type", "text/html; charset=utf-8")
                    .body(PAGE)
                    .build()
            }
        try {
            // By its address: the test's phone finds no name on the internet.
            val link = "http://127.0.0.1:${page.port}/lauchpuffer"
            val saved = SavedStateHandle()
            val shared = open(saved, sharedUrl = link)
            assertTrue("the screen shows the import from the first moment", shared.state.value.isImporting)
            shared.state.launchIn(screen)

            app.until {
                shared.state.value.import
                    ?.outcome != null
            }
            val outcome =
                shared.state.value.import
                    ?.outcome
            assertEquals("$outcome", "Lauchpuffer", (outcome as? ImportOutcome.Added)?.name)

            val restored = open(saved, sharedUrl = link)
            restored.state.launchIn(screen)
            assertFalse(restored.shown.isImporting)
            assertEquals(link, restored.shown.input)
            assertEquals(1, page.requestCount)
            assertEquals(
                listOf("Lauchpuffer"),
                runBlocking {
                    app.container.recipes
                        .read(RecipeQuery())
                        .map { it.name }
                },
            )
        } finally {
            page.close()
        }
    }

    @Test
    fun `a recipe's text, or anything else but a web link, shared to Aroma fills the field and waits for the import button`() {
        val text = open(sharedText = CAPTION)
        text.state.launchIn(screen)
        assertEquals(CAPTION, text.state.value.input)
        assertFalse(text.state.value.isImporting)
        assertTrue(text.state.value.canImport)

        val other = open(sharedUrl = "intent://scan#Intent;end")
        assertEquals("intent://scan#Intent;end", other.state.value.input)
        assertFalse(other.state.value.isImporting)
    }

    @Test
    fun `copied text is offered beside a link alone, and pasted below it`() {
        val vm = open()
        vm.state.launchIn(screen)
        vm.onInputChange(LINK)

        vm.onClipboardChange(Copied(isLink = true, at = now))
        assertNull("a second link has no place", vm.shown.pasteOffer)

        vm.onClipboardChange(Copied(isLink = false, at = now))
        assertEquals(PasteOffer.Text, vm.shown.pasteOffer)

        vm.paste(CAPTION)
        assertEquals("$LINK\n\n$CAPTION", vm.shown.input)
        assertEquals(ImportInput(LINK, CAPTION), ImportInput.of(vm.shown.input))
        assertNull(vm.shown.pasteOffer)
    }

    private fun open(
        saved: SavedStateHandle = SavedStateHandle(),
        sharedUrl: String? = null,
        sharedText: String? = null,
    ): AddRecipeViewModel {
        val container = app.container
        val vm =
            AddRecipeViewModel(
                container.recipes,
                container.imports,
                container.settings,
                container.aiSettings,
                sharedUrl,
                shownJob = null,
                saved,
                sharedText,
            ) { now }
        return vm.also(opened::add)
    }

    /** The view model's state as the screen shows it, once its work on the main thread is done. */
    private val AddRecipeViewModel.shown: AddRecipeUiState
        get() {
            shadowOf(Looper.getMainLooper()).idle()
            return state.value
        }

    private companion object {
        const val LINK = "https://example.com/lauchpuffer"
        const val CAPTION = "Lauchpuffer\n\nZutaten:\n2 Stangen Lauch\n2 Eier"

        /** A recipe's page as recipe sites describe it for search engines. */
        val PAGE =
            """
            <html><head><script type="application/ld+json">
            {"@context": "https://schema.org", "@type": "Recipe", "name": "Lauchpuffer",
             "recipeIngredient": ["2 Stangen Lauch", "2 Eier"], "recipeInstructions": "Alles verrühren und ausbacken."}
            </script></head><body><h1>Lauchpuffer</h1></body></html>
            """.trimIndent()
    }
}
