package app.aroma.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.ServerReading
import app.aroma.data.settings.SettingsRepository
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
import app.aroma.testing.SteppingClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AutoBackupsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val data = LocalData()
    private val dataStore by lazy { PreferenceDataStoreFactory.create(scope = scope) { File(temp.root, "settings.preferences_pb") } }
    private val folder by lazy { DirectoryFolder(temp.newFolder("backups")) }

    private val clock = SteppingClock(Instant.parse("2026-12-05T03:00:00Z"), ZoneOffset.UTC, step = Duration.ofMinutes(1))

    private val log by lazy { BackupLog(dataStore) }
    private val backups by lazy {
        val settings = SettingsRepository(dataStore)
        val ai = AiSettings(dataStore, PlainCipher, flowOf(ServerReading()))
        Backups(data.database, data.recipes, data.photos, settings, ai, log, "1.2.0", data.clock, { it() })
    }
    private val auto by lazy { AutoBackups(context, dataStore, data.database, backups, log, { folder }, clock) }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
    }

    @After
    fun tearDown() {
        data.close()
        scope.cancel()
    }

    private class DirectoryFolder(val directory: File) : BackupFolder {
        var failure: IOException? = null
        var stuck = false

        override suspend fun name(): String = directory.name

        override suspend fun files(): List<String> = directory.list().orEmpty().toList()

        override suspend fun write(name: String, write: suspend (OutputStream) -> Unit) {
            failure?.let { throw it }
            File(directory, name).outputStream().use { write(it) }
        }

        override suspend fun delete(name: String) {
            check(!stuck) { "The provider keeps the file" }
            File(directory, name).delete()
        }
    }

    private fun chooseFolder() = runBlocking { auto.setFolder(Uri.parse("content://test/tree/backups")) }

    @Test
    fun `a backup goes into the folder with the time in its name, and only the last five stay`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()

            repeat(7) { assertTrue(auto.backUp()) }

            val kept = folder.directory.list()!!.sorted()
            assertEquals((2..6).map { "aroma-backup-2026-12-05-03%02d.zip".format(it) }, kept)
            assertEquals("backups", auto.state.first().folderName)
            val status = log.status.first()
            assertNotNull(status.last)
            assertFalse(status.failed)
        }

    @Test
    fun `a phone without any data makes no backup, so the ones that hold some stay`() =
        runBlocking {
            chooseFolder()
            File(folder.directory, "aroma-backup-2026-12-01-0300.zip").writeText("an older backup")

            assertTrue(auto.backUp())

            assertEquals(listOf("aroma-backup-2026-12-01-0300.zip"), folder.directory.list()!!.toList())
        }

    @Test
    fun `backups saved by hand stay, and an old backup that cannot be removed does not fail the new one`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()
            File(folder.directory, "aroma-backup-2026-12-01.zip").writeText("saved by hand")
            File(folder.directory, "aroma-backup-old-phone.zip").writeText("saved by hand")

            repeat(6) { assertTrue(auto.backUp()) }
            folder.stuck = true
            assertTrue(auto.backUp())

            val kept = folder.directory.list()!!.sorted()
            assertTrue("aroma-backup-2026-12-01.zip" in kept)
            assertTrue("aroma-backup-old-phone.zip" in kept)
            assertEquals(5 + 1 + 2, kept.size)
            assertFalse(log.status.first().failed)
        }

    @Test
    fun `a backup that fails is noted until the next one succeeds`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()
            folder.failure = IOException("No room left")

            assertFalse(auto.backUp())
            assertEquals(BackupStatus(failed = true), log.status.first())

            folder.failure = null
            assertTrue(auto.backUp())
            assertFalse(log.status.first().failed)
        }
}
