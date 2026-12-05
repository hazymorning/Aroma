package app.aroma.data.sync.mealie

import android.content.Context
import android.graphics.Bitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * The real Mealie server the live tests run against, set by MEALIE_TEST_URL, MEALIE_TEST_USER and
 * MEALIE_TEST_PASSWORD; without them those tests are skipped:
 *
 *     MEALIE_TEST_URL=http://localhost:9000 MEALIE_TEST_USER=... MEALIE_TEST_PASSWORD=... \
 *         ./gradlew :app:testDebugUnitTest --tests 'app.aroma.data.sync.mealie.Live*'
 *
 * The tests make their own data under names of their own, and remove it again, so a server in use is fine.
 */
object LiveMealie {
    val url: String? = System.getenv("MEALIE_TEST_URL")?.takeIf { it.isNotBlank() }
    val user: String get() = System.getenv("MEALIE_TEST_USER").orEmpty()
    val password: String get() = System.getenv("MEALIE_TEST_PASSWORD").orEmpty()

    /** The server as a user types it, without the scheme Aroma finds itself. */
    val host: String get() = url.orEmpty().removePrefix("http://").removePrefix("https://")

    /** Skips the test where no server is set. */
    fun assumeConfigured() = assumeTrue("MEALIE_TEST_URL is not set", url != null)

    /** A name no other test run uses, so what a run makes is told apart. */
    fun unique(name: String) = "$name ${UUID.randomUUID().toString().take(SUFFIX)}"

    /** A small photo as a camera's JPEG. */
    fun jpeg(color: Int): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap
            .createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888)
            .apply { eraseColor(color) }
            .compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    private const val SUFFIX = 8
    private const val PHOTO_WIDTH = 64
    private const val PHOTO_HEIGHT = 48
    private const val QUALITY = 90
}

/** The words a test's sync writes. */
object TestWords : SyncWords {
    override fun duration(seconds: Int): String = "${seconds / SECONDS_PER_MINUTE} min"

    override fun madeThis(user: String): String = "$user made this"

    override fun otherVersion(name: String, day: LocalDate): String = "$name (other version, $day)"

    private const val SECONDS_PER_MINUTE = 60
}

/**
 * A phone of a sync test: its own data, its own settings, signed in to a Mealie, and the sync and the
 * imports as the app runs them, the imports waiting for Mealie a short while only. [clock] is the
 * phone's; against a real server, the real one, so the two agree on what is newer.
 */
class SyncPhone(
    name: String,
    folder: File,
    scope: CoroutineScope,
    clock: Clock,
    userAgent: String = "Aroma-Test",
) : Closeable {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder, "$name.preferences_pb") }
    val data = LocalData(clock) { sync }
    val connection: MealieConnection =
        MealieConnection(SessionStore(dataStore, PlainCipher), MealieClientFactory(userAgent) { connection.credentials() }, name)
    val sync: MealieSync = MealieSync(context, connection, dataStore, data.database, data.recipes, data.photos, { TestWords }, scope, clock)
    val imports: MealieImports =
        MealieImports(
            connection,
            sync,
            dataStore,
            data.database,
            data.recipes,
            data.photos,
            { TestWords },
            scope,
            clock,
            patience = IMPORT_PATIENCE,
            lookout = IMPORT_LOOKOUT,
            checkEvery = IMPORT_CHECKS,
        )

    val api: MealieApi get() = connection.api()

    fun signIn(host: String, user: String, password: String) = runBlocking { connection.signIn(connection.probe(host), user, password) }

    fun run(full: Boolean = true): MealieSync.Outcome = runBlocking { sync.run(full) }

    override fun close() {
        runBlocking { connection.end() }
        data.close()
    }

    private companion object {
        val IMPORT_PATIENCE = 3.seconds
        val IMPORT_LOOKOUT = 60.seconds
        val IMPORT_CHECKS = 100.milliseconds
    }
}
