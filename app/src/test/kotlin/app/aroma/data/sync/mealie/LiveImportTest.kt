package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.importer.ImportRequest
import app.aroma.testing.importer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.time.Clock
import java.util.UUID

/** Imports through a real Mealie: its reported capabilities and a link neither side can open. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveImportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var phone: SyncPhone

    @Before
    fun setUp() {
        LiveMealie.assumeConfigured()
        phone = SyncPhone("phone", folder.root, scope, Clock.systemUTC())
        phone.signIn(LiveMealie.host, LiveMealie.user, LiveMealie.password)
    }

    @After
    fun tearDown() {
        if (::phone.isInitialized) phone.close()
        scope.cancel()
    }

    /** One recipe per page, so there are as many pages as recipes. */
    private fun recipeCount(): Int = runBlocking { phone.api.recipes(page = 1, perPage = 1).totalPages }

    @Test
    fun `a link neither the phone nor Mealie can open fails, and leaves nothing behind in Mealie`() {
        val reading = runBlocking { phone.imports.check() }
        assertTrue("Mealie reads links the phone cannot, unless the user says otherwise", reading.links)
        val before = recipeCount()

        val failure =
            runCatching {
                runBlocking {
                    phone.data
                        .importer(server = phone.imports)
                        .import(UUID.randomUUID().toString(), ImportRequest(url = "https://aroma-test.invalid/linsensuppe")) {}
                }
            }.exceptionOrNull()

        assertTrue("$failure", failure is AromaError.ImportFailed)
        assertEquals(before, recipeCount())
        assertTrue(
            runBlocking {
                phone.data.database
                    .mealie()
                    .claims()
            }.isEmpty(),
        )
    }
}
