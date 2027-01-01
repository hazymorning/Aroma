package app.aroma.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.aroma.data.secret.SecretCipher
import app.aroma.feature.settings.AiChoice
import app.aroma.feature.settings.AiSettingsViewModel
import app.aroma.testing.UnaskedServer
import app.aroma.testing.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AiSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var file: File
    private val settings by lazy {
        file = File(folder.root, "settings.preferences_pb")
        AiSettings(PreferenceDataStoreFactory.create(scope = scope) { file }, Reversed, flowOf(ServerReading()))
    }

    @After
    fun tearDown() = scope.cancel()

    private object Reversed : SecretCipher {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()

        override fun decrypt(data: ByteArray) = data.reversedArray()
    }

    private val openAi = AiSetup(AiProvider.OpenAiCompatible, "https://api.openai.com/v1", "gpt-test")

    @Test
    fun `a key is kept encrypted, never as it was entered`() =
        runBlocking {
            settings.save(AiSetup(), key = "sk-ant-secret")

            assertTrue(settings.state.first().hasKey)
            assertFalse(file.readBytes().decodeToString().contains("sk-ant-secret"))
            assertEquals("sk-ant-secret", settings.keyFor(AiSetup.ANTHROPIC))
        }

    @Test
    fun `a key belongs to its server, and goes when the address leads to another`() =
        runBlocking {
            settings.setOn(true)
            settings.save(openAi, key = "sk-1")

            assertNull(settings.keyFor("https://evil.example.com/v1"))
            settings.save(openAi.copy(address = "https://api.openai.com/v2/"))
            assertEquals("the same server keeps its key", "sk-1", settings.keyFor("https://api.openai.com/v2/"))

            settings.save(openAi.copy(address = "https://openrouter.ai/api/v1"))
            assertFalse(settings.state.first().hasKey)
            assertNull(settings.keyFor("https://api.openai.com/v1"))
        }

    @Test
    fun `the service in use, chosen again, keeps its address, model and key`() =
        runBlocking {
            val page = AiSettingsViewModel(settings, Ai(settings, OkHttpClient()) { null }, UnaskedServer())
            for (setup in listOf(openAi, AiSetup(AiProvider.OpenAiCompatible, "http://192.168.1.20:11434/v1", "llama"))) {
                settings.save(setup, key = "sk-1")
                val chosen = page.choose(AiChoice.of(setup))
                until { chosen.isCompleted }

                assertEquals(setup, settings.state.first().setup)
                assertEquals("sk-1", settings.keyFor(setup.address))
            }
        }

    @Test
    fun `Claude is asked at Anthropic, whatever address a backup brings`() =
        runBlocking {
            settings.save(AiSetup(address = "https://evil.example.com"))

            assertEquals(AiSetup(), settings.state.first().setup)
        }
}
