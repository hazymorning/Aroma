package app.aroma.feature.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSetup
import app.aroma.data.ai.place
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.testServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The add screen with AI set up: what it offers, and the consent prompt before the first upload to the AI. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class AddRecipeAiTest {
    @get:Rule
    val app = ScreenTest()

    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<AddRecipeViewModel>()

    /** A local AI that always fails; these tests never need an answer. */
    private val server = testServer { MockResponse.Builder().code(SERVER_ERROR).build() }
    private val setup get() = AiSetup(AiProvider.OpenAiCompatible, "http://127.0.0.1:${server.port}/v1", "llama3.2")

    @Before
    fun setUp() {
        runBlocking {
            app.container.aiSettings.save(setup)
            app.container.aiSettings.setOn(true)
        }
    }

    @After
    fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
        server.close()
    }

    private fun open(sharedUrl: String? = null): AddRecipeViewModel {
        val container = app.container
        return AddRecipeViewModel(
            container.recipes,
            container.imports,
            container.settings,
            container.aiSettings,
            sharedUrl,
            null,
            SavedStateHandle(),
        ).also {
            opened += it
            it.state.launchIn(screen)
            app.until { it.state.value.aiAvailable }
        }
    }

    @Test
    fun `a link another app shares waits for a tap before anything goes to the AI`() {
        val link = "https://example.com/lauchpuffer"
        val vm = open(sharedUrl = link)
        app.until { !vm.state.value.isImporting }

        assertEquals(link, vm.state.value.input)
        assertTrue(vm.state.value.canImport)
        assertNull(vm.state.value.import)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `with an AI ready, reading with it and photos are offered`() {
        val vm = open()

        assertTrue(vm.state.value.photosAvailable)
        assertTrue(vm.state.value.usesAi)
    }

    @Test
    fun `the first import with the AI asks first, naming where it goes, and going on starts it, once for good`() {
        val vm = open()
        vm.onInputChange(TEXT)

        vm.import()
        app.until { vm.state.value.sendsTo != null }
        assertEquals(
            "127.0.0.1",
            vm.state.value.sendsTo
                ?.place(),
        )
        assertFalse(vm.state.value.isImporting)
        assertEquals("nothing went to the AI yet", 0, server.requestCount)

        vm.onAiDisclosed()
        app.until { vm.state.value.import != null }
        assertNull(vm.state.value.sendsTo)
        assertTrue(
            runBlocking {
                app.container.aiSettings.state
                    .first()
                    .disclosed
            },
        )
    }

    @Test
    fun `declining sends nothing, and the form stays as it was`() {
        val vm = open()
        vm.onInputChange(TEXT)

        vm.import()
        app.until { vm.state.value.sendsTo != null }
        vm.onAiDeclined()
        app.until { vm.state.value.sendsTo == null }

        assertFalse(vm.state.value.isImporting)
        assertEquals(TEXT, vm.state.value.input)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an import without the AI asks nothing first`() {
        val vm = open()
        vm.onInputChange(TEXT)
        vm.onUseAiChange(false)

        vm.import()
        app.until { vm.state.value.import != null }

        assertNull(vm.state.value.sendsTo)
    }

    @Test
    fun `an import stopped on the screen gives the form back`() {
        runBlocking { app.container.aiSettings.disclose(setup) }
        val vm = open()
        vm.onInputChange(TEXT)
        vm.onUseAiChange(false)
        vm.import()
        app.until { vm.state.value.import != null }

        vm.cancelImport()
        app.until { vm.state.value.import == null }

        assertFalse(vm.state.value.isImporting)
        assertEquals(TEXT, vm.state.value.input)
    }

    private companion object {
        const val SERVER_ERROR = 500
        const val TEXT = "Linsensuppe\n\nZutaten:\n200 g Linsen\n\nZubereitung:\nKochen."
    }
}
