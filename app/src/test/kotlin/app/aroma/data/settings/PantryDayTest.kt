package app.aroma.data.settings

import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class PantryDayTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `what is at hand counts for its day, and the next day starts without it`() =
        runBlocking {
            val settings = screen.container.settings
            val today = LocalDate.now()
            val tomorrow = today.plusDays(1)
            listOf("Linsen", "Reis").forEach { food -> settings.changePantry(today) { it + food } }
            val stored = settings.settings.first()
            assertEquals(listOf(listOf("Linsen", "Reis"), emptyList()), listOf(today, tomorrow).map(stored::pantrySince))

            settings.changePantry(tomorrow) { it + "Brot" }

            assertEquals(listOf("Brot"), settings.settings.first().pantry)
        }
}
