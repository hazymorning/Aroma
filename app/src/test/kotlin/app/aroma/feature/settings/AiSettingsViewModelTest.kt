package app.aroma.feature.settings

import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSetup
import app.aroma.data.sync.AfterDisconnect
import app.aroma.testing.FakeMealie
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.json
import app.aroma.testing.testServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The AI's settings: a service, its address, the key and the model, each kept as it is chosen, and the test of them all. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class AiSettingsViewModelTest {
    @get:Rule
    val app = ScreenTest()

    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<AiSettingsViewModel>()

    /** A service of the user's own on this machine, which answers with the models it offers. */
    @Volatile
    private var models: MockResponse = json("""{"data":[{"id":"llama3.2:latest"},{"id":"mistral-small"}]}""")
    private val server: MockWebServer = testServer { models }

    @After
    fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
        server.close()
    }

    private fun open(): AiSettingsViewModel =
        AiSettingsViewModel(app.container.aiSettings, app.container.ai, app.container.serverImports).also {
            opened += it
            it.state.launchIn(screen)
        }

    private val AiSettingsViewModel.shown get() = state.value

    /** By its address: the test's app reaches no name, as a phone without a connection. */
    private val ownAddress get() = "http://127.0.0.1:${server.port}/v1"

    @Test
    fun `Claude comes set up but off, waiting for its key`() {
        val vm = open()
        app.until { vm.shown.ai.setup == AiSetup() }

        assertFalse(vm.shown.ai.on)
        assertEquals(AiChoice.Claude, vm.shown.choice)
        assertFalse(vm.shown.ai.hasKey)
    }

    @Test
    fun `Mealie's AI is there to choose while Mealie is connected, and its test asks Mealie again`() {
        val vm = open()
        app.until { vm.shown.ai.setup == AiSetup() }
        assertFalse(AiChoice.Mealie in vm.shown.choices)
        FakeMealie().use { mealie ->
            val sync = app.container.sync
            runBlocking { sync.connect(sync.find(mealie.url), mealie.email, mealie.password) }
            app.until { AiChoice.Mealie in vm.shown.choices }

            vm.choose(AiChoice.Mealie)
            vm.setOn(true)
            app.until { vm.shown.choice == AiChoice.Mealie && vm.shown.ai.on }
            assertFalse("Mealie has no AI yet", vm.shown.ai.ready)

            mealie.ai = { FakeMealie.Made("Suppe") }
            vm.testConnection()
            app.until { vm.shown.ai.ready }
            assertEquals(mealie.url, vm.shown.ai.setup.address)
            runBlocking { sync.disconnect(AfterDisconnect.KeepData) }
        }
    }

    @Test
    fun `a service that answers as OpenAI's does takes its address, and its model is chosen next`() {
        val vm = open()
        val mistral = AiSetup.Compatible.first { it.name == "Mistral" }

        vm.choose(AiChoice.Compatible(mistral))
        app.until { vm.shown.choice == AiChoice.Compatible(mistral) }

        assertEquals(AiSetup(AiProvider.OpenAiCompatible, mistral.address, model = ""), vm.shown.ai.setup)
    }

    @Test
    fun `an address of the user's own is kept only as a web address`() {
        val vm = open()
        vm.choose(AiChoice.OtherAddress)
        app.until { vm.shown.choice == AiChoice.OtherAddress }

        assertFalse(vm.setAddress("Ollama im Keller"))
        assertTrue(vm.setAddress(" $ownAddress "))
        app.until { vm.shown.ai.setup.address == ownAddress }
    }

    @Test
    fun `a key is kept for the service, taken away on request, and goes with a service of another server`() {
        val vm = open()
        vm.setKey("sk-ant-1")
        app.until { vm.shown.ai.hasKey }

        vm.removeKey()
        app.until { !vm.shown.ai.hasKey }

        vm.setKey("sk-ant-2")
        app.until { vm.shown.ai.hasKey }
        vm.choose(AiChoice.Compatible(AiSetup.Compatible.first()))
        app.until { vm.shown.choice != AiChoice.Claude }
        assertFalse(vm.shown.ai.hasKey)
    }

    @Test
    fun `the test asks the service for its models, and tells whether the model chosen is among them`() {
        val vm = open()
        vm.choose(AiChoice.OtherAddress)
        app.until { vm.shown.choice == AiChoice.OtherAddress }
        vm.setAddress(ownAddress)
        app.until { vm.shown.ai.setup.address == ownAddress }

        vm.testConnection()
        app.until { vm.shown.test is ConnectionTest.Answered }
        assertEquals(listOf("llama3.2:latest", "mistral-small"), (vm.shown.test as ConnectionTest.Answered).models)
        assertEquals(ModelList.Loaded(listOf("llama3.2:latest", "mistral-small")), vm.shown.models)

        vm.setModel("mistral-small")
        app.until { vm.shown.ai.setup.model == "mistral-small" }
        assertTrue("the answer holds while the service is the same", vm.shown.test is ConnectionTest.Answered)
    }

    @Test
    fun `a test that fails says why, and another service starts it over`() {
        models = MockResponse.Builder().code(UNAUTHORIZED).build()
        val vm = open()
        vm.choose(AiChoice.OtherAddress)
        app.until { vm.shown.choice == AiChoice.OtherAddress }
        vm.setAddress(ownAddress)
        app.until { vm.shown.ai.setup.address == ownAddress }

        vm.testConnection()
        app.until { vm.shown.test is ConnectionTest.Failed }
        val error = (vm.shown.test as ConnectionTest.Failed).error
        assertEquals(AromaError.AiFailed.Reason.KeyRejected, (error as AromaError.AiFailed).reason)

        vm.choose(AiChoice.Claude)
        app.until { vm.shown.choice == AiChoice.Claude }
        assertEquals(ConnectionTest.None, vm.shown.test)
        assertNull((vm.shown.models as? ModelList.Loaded)?.models)
    }

    private companion object {
        const val UNAUTHORIZED = 401
    }
}
