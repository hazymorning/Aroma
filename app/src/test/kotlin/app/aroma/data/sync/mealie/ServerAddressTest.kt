package app.aroma.data.sync.mealie

import app.aroma.data.inTheClear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerAddressTest {
    private fun candidates(input: String) = ServerAddress.candidates(input).map { it.toString() }

    @Test
    fun `without a scheme https is tried before http`() {
        assertEquals(listOf("https://mealie.home/", "http://mealie.home/"), candidates("mealie.home"))
    }

    @Test
    fun `public addresses never fall back to plain http unless it is typed`() {
        assertEquals(listOf("https://mealie.example.com/"), candidates("mealie.example.com"))
        assertEquals(listOf("https://203.0.113.7:9000/"), candidates("203.0.113.7:9000"))
        assertEquals(listOf("http://mealie.example.com/"), candidates("http://mealie.example.com"))
    }

    @Test
    fun `plain http is in the clear beyond the home network only`() {
        assertTrue(inTheClear("http://mealie.example.com"))
        assertTrue(inTheClear("http://203.0.113.7:9000"))
        assertFalse(inTheClear("https://mealie.example.com"))
        assertFalse(inTheClear("http://192.168.1.5:9000"))
        assertFalse(inTheClear("http://mealie.fritz.box"))
    }
}
