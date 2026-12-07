package app.aroma.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A key is bound to one server and flagged when it would cross the internet unencrypted. */
class AiSetupTest {
    private fun compatible(address: String) = AiSetup(AiProvider.OpenAiCompatible, address, "model")

    @Test
    fun `plain HTTP to the internet sends a key in the clear, to this phone or the home network it does not`() {
        listOf("http://api.example.com/v1", "http://203.0.113.9:8080/v1").forEach { assertTrue(it, compatible(it).sendsKeyInTheClear) }
        listOf(
            "https://api.example.com/v1",
            "http://localhost:11434/v1",
            "http://127.0.0.1:1234/v1",
            "http://192.168.1.20:11434/v1",
            "http://10.0.0.5/v1",
            "http://172.16.4.2/v1",
            "http://ollama.local:11434/v1",
            "http://server.lan/v1",
            "http://server.home.arpa/v1",
            "http://ollama:11434/v1",
            "http://kitchen.tail1234.ts.net/v1",
            "http://[fd12:3456::1]:11434/v1",
            "http://[fe80::1]/v1",
        ).forEach { assertFalse(it, compatible(it).sendsKeyInTheClear) }
    }

    @Test
    fun `a key belongs to a server, whatever the path`() {
        assertEquals("https://api.openai.com:443", compatible("https://api.openai.com/v1").server)
        assertEquals(compatible("https://api.openai.com/v1").server, compatible("https://api.openai.com/other/v1/").server)
        assertEquals("http://192.168.1.20:11434", compatible("http://192.168.1.20:11434/v1").server)
        assertNull(compatible("Ollama zu Hause").server)
    }

    @Test
    fun `a service Aroma knows is named, one of the user's own is not`() {
        assertEquals("Anthropic", AiSetup().serviceName)
        assertEquals("Mistral", compatible("https://api.mistral.ai/v1").serviceName)
        assertEquals("Ollama", compatible("http://localhost:11434/v1").serviceName)
        assertNull(compatible("http://192.168.1.20:11434/v1").serviceName)
        assertEquals("Anthropic (api.anthropic.com)", AiSetup().place())
        assertEquals("192.168.1.20", compatible("http://192.168.1.20:11434/v1").place())
    }
}
