package app.aroma.feature.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Photos on the add screen: enough to import on their own, sent with the import, kept through the
 * end of the app; shared from another app, copied in for a look, where the server reads photos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddRecipePhotosTest {
    @get:Rule(order = 0)
    val app = ScreenTest()

    @get:Rule(order = 1)
    val folder = TemporaryFolder()

    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<AddRecipeViewModel>()

    @After
    fun tearDown() {
        // What the screens started would otherwise go on in the next test.
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
    }

    @Test
    fun `photos alone wait for an AI to read them before they can be imported`() {
        val vm = open(SavedStateHandle())
        var shown = vm.state.value
        vm.state.onEach { shown = it }.launchIn(screen)

        vm.addPhotos(listOf(Uri.fromFile(photo())))
        app.until { shown.photos.singleOrNull()?.file != null }

        assertFalse(shown.canImport)
        vm.import()
        assertFalse(shown.isImporting)
    }

    @Test
    fun `photos added are still there after Android ended the app`() {
        val saved = SavedStateHandle()
        val vm = open(saved)
        vm.state.launchIn(screen)
        vm.addPhotos(listOf(Uri.fromFile(photo()), Uri.fromFile(photo())))
        app.until {
            vm.state.value.photos
                .count { it.file != null } == 2
        }

        val restored = open(saved).state.value.photos

        assertEquals(
            vm.state.value.photos
                .map { it.file },
            restored.map { it.file },
        )
    }

    @Test
    fun `photos shared while no AI is set up wait aside, and the screen says why`() {
        val shared = listOf(photo(), photo())

        val vm = open(SavedStateHandle(), shared.map(Uri::fromFile))
        vm.state.launchIn(screen)
        app.until { vm.state.value.photosNote == PhotosNote.Unreadable }

        assertTrue(
            vm.state.value.photos
                .isEmpty(),
        )
        assertFalse(vm.state.value.isImporting)
        assertTrue("the shared files stay the other app's", shared.all { it.exists() })
    }

    private fun open(saved: SavedStateHandle, shared: List<Uri> = emptyList()): AddRecipeViewModel {
        val container = app.container
        return AddRecipeViewModel(
            container.recipes,
            container.imports,
            container.settings,
            container.aiSettings,
            null,
            shownJob = null,
            saved,
            sharedPhotos = shared,
        ).also(opened::add)
    }

    private fun photo(): File {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFC8A165.toInt()) }
        return folder.newFile().apply { outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    }
}
