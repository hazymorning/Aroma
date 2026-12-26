package app.aroma.data.sync.mealie

import android.util.Base64
import app.aroma.data.secret.open
import app.aroma.testing.PlainCipher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionTest {
    @Test
    fun `a session saved by an earlier version still loads`() {
        val saved =
            """{"serverUrl":"https://mealie.example","token":"secret","userId":"u1","username":"mara",""" +
                """"fullName":"Mara","photoKey":"2026-11-20T10:00:00"}"""
        val sealed = Base64.encodeToString(PlainCipher.encrypt(saved.encodeToByteArray()), Base64.NO_WRAP)

        val session = runBlocking { PlainCipher.open(sealed, Session.serializer()) }

        assertEquals("u1", session?.userId)
        assertEquals("Mara", session?.fullName)
    }
}
