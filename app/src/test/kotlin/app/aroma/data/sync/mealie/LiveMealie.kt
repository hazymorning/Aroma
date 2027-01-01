package app.aroma.data.sync.mealie

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.util.UUID
import kotlin.time.Duration

@RunWith(RobolectricTestRunner::class)
abstract class LiveMealie {
    @get:Rule
    val folder = TemporaryFolder()

    protected val url = setting("MEALIE_TEST_URL")
    private val typedAddress = url.substringAfter("://")
    private val phones = mutableListOf<SyncPhone>()
    private val made = mutableListOf<suspend (MealieApi) -> Unit>()

    @Before
    fun setUp() = assumeTrue("MEALIE_TEST_URL is not set", url.isNotBlank())

    @After
    fun tearDown() {
        phones.firstOrNull()?.api?.let { api -> runBlocking { made.reversed().forEach { remove -> runCatching { remove(api) } } } }
        phones.forEach { it.close() }
    }

    private fun setting(name: String) = System.getenv(name).orEmpty()

    protected suspend fun phone(typing: Duration = Duration.ZERO): SyncPhone =
        SyncPhone("phone${phones.size}", folder.root, Clock.systemUTC()).also {
            phones += it
            val server = it.connection.probe(typedAddress)
            delay(typing)
            it.connection.signIn(server, setting("MEALIE_TEST_USER"), setting("MEALIE_TEST_PASSWORD"))
        }

    protected fun unique(name: String) = "$name ${UUID.randomUUID().toString().take(8)}"

    protected fun afterwards(remove: suspend (MealieApi) -> Unit) {
        made += remove
    }

    /** Mealie 2.0 can't delete a favorite. */
    protected fun removeRecipe(id: String) =
        afterwards { api ->
            api.setRating(api.currentUser().id, id, RatingUpdateDto(0.0, isFavorite = false))
            api.deleteRecipe(id)
        }

    protected fun removeOrganizer(kind: String, name: String) =
        afterwards { api ->
            for (made in api.organizers(kind).items) if (made.text("name") == name) api.deleteOrganizer(kind, made.id)
        }
}
