package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.testing.FakeMealie
import app.aroma.testing.testServer
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SignInTest(version: FakeMealie.Version) : MealieTest(version) {
    private suspend fun signedOut(): SyncPhone = phone().also { it.connection.end() }

    @Test
    fun `behind an address that leads elsewhere, the password is only sent to where it leads`() =
        runBlocking {
            val phone = signedOut()
            val leadsOn = {
                MockResponse
                    .Builder()
                    .code(301)
                    .addHeader("Location", "${mealie.url}/api/app/about")
                    .build()
            }
            testServer { leadsOn() }.use { typed ->
                phone.signIn(typed.url("/").toString(), mealie.email, mealie.password)

                val session = phone.connection.session.value
                assertEquals(mealie.url, session?.serverUrl)
                assertEquals(1, typed.requestCount)
            }
        }

    @Test
    fun `another server the phone asks does not get the token`() =
        runBlocking<Unit> {
            val phone = phone()
            testServer { MockResponse(code = 404) }.use { other ->
                runCatching { phone.connection.probe(other.url("/").toString()) }
                assertNull(other.takeRequest().headers["Authorization"])
            }
        }

    @Test
    fun `a sign-in without a token of its own is only kept if Mealie refuses to give one`() =
        runBlocking<Unit> {
            val phone = signedOut()
            val tokens = "/api/users/api-tokens"

            mealie.fail(tokens, 502)
            assertThrows(AromaError.Server::class.java) { runBlocking { phone.signIn() } }
            assertNull(phone.connection.session.value)

            mealie.fail(tokens, 403)
            phone.signIn()
            val session = phone.connection.session.value
            assertNotNull(session)
            assertNull(session?.tokenId)
        }
}
