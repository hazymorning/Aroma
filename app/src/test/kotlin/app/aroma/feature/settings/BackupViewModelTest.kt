package app.aroma.feature.settings

import android.net.Uri
import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.backup.Documents
import app.aroma.data.backup.RestoreMode
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Backing up by hand into a file, and restoring one after a look at it, as the backup's page does it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class BackupViewModelTest {
    @get:Rule(order = 0)
    val app = ScreenTest()

    @get:Rule(order = 1)
    val temp = TemporaryFolder()

    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<BackupViewModel>()

    @After
    fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
    }

    /** Files the user picks, as files of the test by the last part of their address; [full], a disk that takes only a little. */
    private inner class Files : Documents {
        var full = false

        fun file(uri: Uri) = File(temp.root, uri.lastPathSegment!!)

        override fun read(uri: Uri): InputStream = file(uri).inputStream()

        override fun write(uri: Uri): OutputStream {
            val out = file(uri).outputStream()
            if (!full) return out
            return object : FilterOutputStream(out) {
                private var written = 0

                override fun write(byte: Int) {
                    if (++written > ROOM) throw IOException("No room left")
                    super.write(byte)
                }
            }
        }

        override fun delete(uri: Uri) {
            file(uri).delete()
        }
    }

    private val files = Files()

    private fun open(): Pair<BackupViewModel, List<BackupEvent>> {
        val container = app.container
        val vm = BackupViewModel(container.backups, container.autoBackups, files, container.settings).also(opened::add)
        vm.state.launchIn(screen)
        return vm to app.collect(vm.events)
    }

    @Test
    fun `a backup is written into the file picked, and restored from it after a look at it`() {
        app.addRecipe("Linsensuppe", ingredients = listOf("200 g Linsen"))
        app.addRecipe("Brot")
        val (vm, events) = open()
        val file = Uri.parse("content://test/aroma-backup.zip")

        vm.export(file)
        app.until { events.isNotEmpty() }
        assertEquals(BackupEvent.Exported(2), events.single())
        assertTrue(files.file(file).length() > 0)

        vm.pick(file)
        app.until { vm.state.value.preview != null }
        assertEquals(
            2,
            vm.state.value.preview!!
                .recipes,
        )

        vm.restore(RestoreMode.Merge)
        app.until { events.size == 2 }
        assertEquals(BackupEvent.Restored, events.last())
        assertNull(vm.state.value.preview)
        assertNull(vm.state.value.work)
    }

    @Test
    fun `a file that is no backup says so, and a file that cannot be read says that`() {
        val (vm, events) = open()
        val notABackup = Uri.parse("content://test/notes.zip")
        files.file(notABackup).writeText("Einkaufsliste")

        vm.pick(notABackup)
        app.until { events.isNotEmpty() }
        assertEquals(
            AromaError.BackupUnreadable.Reason.NotABackup,
            ((events.last() as BackupEvent.Failed).error as AromaError.BackupUnreadable).reason,
        )

        vm.pick(Uri.parse("content://test/gone.zip"))
        app.until { events.size == 2 }
        assertTrue((events.last() as BackupEvent.Failed).error is AromaError.FileFailed)
        assertNull(vm.state.value.preview)
    }

    @Test
    fun `a backup that could not be written whole leaves no file behind`() {
        app.addRecipe("Linsensuppe")
        val (vm, events) = open()
        val file = Uri.parse("content://test/aroma-backup.zip")
        files.full = true

        vm.export(file)
        app.until { events.isNotEmpty() }

        assertTrue((events.single() as BackupEvent.Failed).error is AromaError.FileFailed)
        assertFalse(files.file(file).exists())
    }

    private companion object {
        /** As much as the full disk takes: less than any backup. */
        const val ROOM = 100
    }
}
