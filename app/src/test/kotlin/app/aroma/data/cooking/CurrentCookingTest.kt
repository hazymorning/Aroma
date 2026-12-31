package app.aroma.data.cooking

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.aroma.core.model.Recipe
import app.aroma.core.model.Step
import app.aroma.data.settings.StoredValue
import app.aroma.testing.LocalData
import app.aroma.testing.until
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class CurrentCookingTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
    private val stored = StoredValue(store, "cooking", Cooking.serializer())
    private val data = LocalData()
    private lateinit var soup: String

    @Before
    fun addRecipe() {
        val steps = List(4) { Step(id = "step$it", text = "Schritt $it") }
        soup = runBlocking { data.recipes.add(Recipe(id = "", name = "Linsensuppe", steps = steps)) }
    }

    @After
    fun close() {
        scope.cancel()
        data.close()
    }

    @Test
    fun `a dish is still being cooked after Aroma was closed`() {
        val begun = Cooking(soup, scale = 2.0, step = 2, ticked = setOf("lentils", "onion"))
        whileOpen { it.keep(begun) }

        whileOpen(afterHours = 3) { assertEquals(begun, it.current.value?.copy(until = 0)) }
    }

    @Test
    fun `it is given up when nothing has been done for twelve hours`() {
        whileOpen { it.keep(Cooking(soup)) }
        whileOpen(afterHours = 11) { it.keep(Cooking(soup, step = 2)) }

        whileOpen(afterHours = 22) { assertEquals(2, it.current.value?.step) }
        whileOpen(afterHours = 24) { assertNull(it.current.value) }
    }

    @Test
    fun `the twelve hours begin when the last timer has rung`() {
        whileOpen(timerRingsInHours = 8) { it.keep(Cooking(soup)) }

        whileOpen(afterHours = 19) { assertEquals(soup, it.current.value?.recipeId) }
        whileOpen(afterHours = 21) { assertNull(it.current.value) }
    }

    @Test
    fun `a deleted recipe is not being cooked any more`() =
        whileOpen { cooking ->
            cooking.keep(Cooking(soup))

            runBlocking { data.recipes.delete(soup) }

            until { cooking.current.value == null }
        }

    @Test
    fun `a recipe that loses steps goes on at its last one`() =
        whileOpen { cooking ->
            cooking.keep(Cooking(soup, step = 3))

            runBlocking { data.recipes.change(soup) { it.copy(steps = it.steps.take(2)) } }

            until { cooking.current.value?.step == 1 }
        }

    @Test
    fun `the end of one dish leaves another alone`() =
        whileOpen { cooking ->
            cooking.keep(Cooking(soup))

            cooking.end("bread")
            assertEquals(soup, cooking.current.value?.recipeId)

            cooking.end(soup)
            assertNull(cooking.current.value)
        }

    /** Aroma is closed again once everything is stored. */
    private fun whileOpen(afterHours: Long = 0, timerRingsInHours: Long = 0, use: (CurrentCooking) -> Unit) {
        val open = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val clock = Clock.fixed(NOON + Duration.ofHours(afterHours), ZoneOffset.UTC)
        val cooking = CurrentCooking(store, data.recipes, clock, open) { Duration.ofHours(timerRingsInHours).toMillis() }
        runBlocking { cooking.load() }
        use(cooking)
        until { runBlocking { stored.read() } == cooking.current.value }
        open.cancel()
    }

    private companion object {
        val NOON: Instant = Instant.parse("2026-11-23T12:00:00Z")
    }
}
