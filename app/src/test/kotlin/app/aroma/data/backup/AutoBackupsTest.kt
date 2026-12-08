package app.aroma.data.backup

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import app.aroma.core.model.Recipe
import app.aroma.data.ai.AiSettings
import app.aroma.data.settings.SettingsRepository
import app.aroma.data.sync.ServerReading
import app.aroma.testing.LocalData
import app.aroma.testing.PlainCipher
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** Automatic backups: chosen folder, last five kept, none without data, each noted in the log, failures reported. */
@RunWith(RobolectricTestRunner::class)
class AutoBackupsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val data = LocalData()
    private val dataStore by lazy { PreferenceDataStoreFactory.create(scope = scope) { File(temp.root, "settings.preferences_pb") } }
    private val folder by lazy { DirectoryFolder(temp.newFolder("backups")) }

    /** Each clock reading returns this and advances it a minute. */
    private var now = Instant.parse("2026-12-05T03:00:00Z")
    private val clock =
        object : Clock() {
            override fun getZone() = ZoneOffset.UTC

            override fun withZone(zone: ZoneId?) = this

            override fun instant(): Instant = now.also { now = now.plusSeconds(MINUTE) }
        }

    private val log by lazy { BackupLog(dataStore) }
    private val backups by lazy {
        val settings = SettingsRepository(dataStore)
        val ai = AiSettings(dataStore, PlainCipher, flowOf(ServerReading()))
        Backups(data.database, data.recipes, data.photos, settings, ai, log, "1.2.0", data.clock)
    }
    private val auto by lazy { AutoBackups(context, dataStore, data.database, backups, log, { folder }, clock) }

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor(SynchronousExecutor()).build())
    }

    @After
    fun tearDown() {
        data.close()
        scope.cancel()
    }

    /** A backup folder on disk; writes throw [failure] if set, and [stuck] files can't be deleted. */
    private class DirectoryFolder(val directory: File) : BackupFolder {
        var failure: Exception? = null
        var stuck = false

        override suspend fun name(): String = directory.name

        override suspend fun files(): List<String> = directory.list().orEmpty().toList()

        override suspend fun write(name: String, write: suspend (OutputStream) -> Unit) {
            failure?.let { throw it }
            File(directory, name).outputStream().use { write(it) }
        }

        override suspend fun delete(name: String) {
            if (stuck) throw IllegalStateException("The provider keeps the file")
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
    fun `a backup the folder takes no more is noted as failed, until one works again`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()
            folder.failure = IOException("gone")

            assertFalse(auto.backUp())
            assertEquals(BackupStatus(last = null, failed = true), log.status.first())

            folder.failure = null
            assertTrue(auto.backUp())
            assertFalse(log.status.first().failed)
        }

    @Test
    fun `choosing the folder again clears a failure, while the last backup stays`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()
            assertTrue(auto.backUp())
            val last = log.status.first().last
            folder.failure = IOException("gone")
            assertFalse(auto.backUp())

            chooseFolder()

            assertEquals(BackupStatus(last = last, failed = false), log.status.first())
        }

    @Test
    fun `a storage that fails in its own way is noted as failed too`() =
        runBlocking {
            data.recipes.add(Recipe(id = "", name = "Suppe"))
            chooseFolder()
            folder.failure = IllegalArgumentException("Unknown authority")

            assertFalse(auto.backUp())
            assertTrue(log.status.first().failed)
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
    fun `backups are planned while there is a folder and an interval, and stop when either goes`() =
        runBlocking {
            val work = WorkManager.getInstance(context)
            auto.setInterval(BackupInterval.Weekly)
            assertTrue(work.getWorkInfosForUniqueWork("auto-backup").get().none { it.state == WorkInfo.State.ENQUEUED })

            chooseFolder()
            assertTrue(work.getWorkInfosForUniqueWork("auto-backup").get().any { it.state == WorkInfo.State.ENQUEUED })

            auto.setInterval(BackupInterval.Off)
            assertTrue(work.getWorkInfosForUniqueWork("auto-backup").get().none { it.state == WorkInfo.State.ENQUEUED })
        }

    private companion object {
        const val MINUTE = 60L
    }
}
