package app.aroma.data.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.aroma.data.secret.SecretCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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

/** The AI as the user sets it up, and its key: kept encrypted, for one server only. */
@RunWith(RobolectricTestRunner::class)
class AiSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var file: File
    private val settings by lazy {
        file = File(folder.root, "settings.preferences_pb")
        AiSettings(PreferenceDataStoreFactory.create(scope = scope) { file }, Reversed)
    }

    @After
    fun tearDown() = scope.cancel()

    /** A cipher a test can tell from no cipher: it turns the bytes around. */
    private object Reversed : SecretCipher {
        override fun encrypt(plain: ByteArray) = plain.reversedArray()

        override fun decrypt(data: ByteArray) = data.reversedArray()
    }

    private val openAi = AiSetup(AiProvider.OpenAiCompatible, "https://api.openai.com/v1", "gpt-test")

    @Test
    fun `the AI is off until switched on, and Claude needs its key`() =
        runBlocking {
            assertNull(settings.current())
            assertFalse(settings.state.first().ready)

            settings.setOn(true)
            assertNull("no key for Claude yet", settings.current())

            settings.save(AiSetup(), key = " sk-ant-1 ")
            assertEquals(AiSetup() to "sk-ant-1", settings.current())
            assertTrue(settings.state.first().ready)
        }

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
    fun `a blank key takes the key away, and a service of the home network needs none, but a model`() =
        runBlocking {
            settings.setOn(true)
            settings.save(openAi, key = "sk-1")
            settings.save(openAi, key = "  ")
            assertFalse(settings.state.first().hasKey)
            assertEquals(openAi to null, settings.current())

            settings.save(openAi.copy(model = ""))
            assertNull(settings.current())
            assertFalse(settings.state.first().ready)
        }

    @Test
    fun `the user is told once for each server what goes there, and everything goes when all data is deleted`() =
        runBlocking {
            settings.setOn(true)
            settings.save(openAi, key = "sk-1")
            settings.disclose(openAi)
            assertTrue(settings.state.first().disclosed)

            settings.save(openAi.copy(address = "https://api.mistral.ai/v1"))
            assertFalse("another server asks again", settings.state.first().disclosed)

            settings.forget()
            val state = settings.state.first()
            assertEquals(AiSettingsState(AiSetup(), on = false, hasKey = false, disclosed = false), state)
        }
}
