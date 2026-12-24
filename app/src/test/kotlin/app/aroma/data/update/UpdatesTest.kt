package app.aroma.data.update

import app.aroma.testing.testServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdatesTest {
    @get:Rule val temp = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val folder get() = temp.root.resolve("update")
    private val apk = ByteArray(300_000) { (it % 251).toByte() }

    @Volatile private var announcedSize = apk.size

    private val server =
        testServer { request ->
            if (request.url.encodedPath == "/latest") {
                val file = "http://${request.url.host}:${request.url.port}/Aroma.apk"
                val asset = """{"name":"Aroma.apk","browser_download_url":"$file","size":$announcedSize}"""
                MockResponse(body = """{"tag_name":"v0.4.0","assets":[$asset]}""")
            } else {
                MockResponse.Builder().body(Buffer().write(apk)).build()
            }
        }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun updates(isAroma: (File) -> Boolean = { true }) =
        Updates(OkHttpClient(), "0.3.0", folder, scope, isAroma, server.url("/latest"))

    private suspend fun Updates.found(): UpdateState.Available {
        checkNow()
        return withTimeout(10_000) { state.first { it is UpdateState.Available } } as UpdateState.Available
    }

    private suspend fun Updates.installed(update: UpdateState.Available): UpdateMessage {
        install(update)
        return withTimeout(10_000) { messages.first() }
    }

    @Test
    fun `a download cut short is not installed`() =
        runBlocking {
            announcedSize = apk.size + 1
            val updates = updates()
            val found = updates.found()

            assertEquals(UpdateMessage.NotDownloaded(found, deviceFull = false), updates.installed(found))
            assertEquals(found, updates.state.value)
            assertFalse(folder.exists())
        }

    @Test
    fun `another app is not installed`() =
        runBlocking {
            val updates = updates(isAroma = { false })

            assertEquals(UpdateMessage.NotAroma, updates.installed(updates.found()))
            assertEquals(0, folder.list()?.size)
        }
}
