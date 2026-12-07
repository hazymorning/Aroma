package app.aroma.feature.editor

import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.CreationExtras
import app.aroma.core.model.Filing
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.PhotoSize
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.reflect.KClass

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorViewModelTest {
    @get:Rule
    val screen = ScreenTest()

    private fun kept(id: String) = checkNotNull(screen.now(screen.container.recipes.recipe(id)))

    @Test
    fun `saving keeps the changes and the new photo, in both sizes the phone shows it in`() {
        val gnocchi = screen.addRecipe("Gnocchi")
        val editor = open(gnocchi.id, SavedStateHandle())
        editor.update { it.copy(name = "Tomaten-Gnocchi") }
        editor.setImage(Uri.parse("content://photos/1"), jpeg())
        editor.save()

        screen.until { !editor.state.value.isSaving }
        runBlocking { withTimeout(TIMEOUT_MILLIS) { editor.saved.first() } }
        val saved = kept(gnocchi.id)
        assertEquals("Tomaten-Gnocchi", saved.name)
        val photo = checkNotNull(saved.photo)
        assertTrue(PhotoSize.entries.all { screen.container.photos.has(photo, it) })
    }

    @Test
    fun `changes come back when Android brings the editor back after ending the app`() {
        val gnocchi = screen.addRecipe("Gnocchi")
        val saved = SavedStateHandle()
        val editor = open(gnocchi.id, saved)
        editor.update { it.copy(name = "Tomaten-Gnocchi", tags = listOf(Organizer.new("Schnell"))) }

        val restored = open(gnocchi.id, saved)

        assertEquals(editor.state.value.form, restored.state.value.form)
    }

    @Test
    fun `a kind of dish and new names are made once, and what is there is taken as it is`() {
        val known = screen.addRecipe("Linsensuppe", categories = listOf("Abendessen")).categories.single()
        val gnocchi = screen.addRecipe("Gnocchi")
        val editor = open(gnocchi.id, SavedStateHandle())
        screen.awaitState(editor.state) { it.allCategories.isNotEmpty() }
        editor.update { form ->
            form
                .filedAs(Filing(form.categories, form.tags).toggle(Meal.Dessert, editor.state.value.allCategories, "Nachtisch"))
                .let { it.copy(categories = it.categories + Organizer.new("abendessen"), tags = listOf(Organizer.new("Schnell"))) }
        }
        editor.save()
        screen.until { !editor.state.value.isSaving }

        val saved = kept(gnocchi.id)
        assertEquals(listOf("Nachtisch", "Abendessen"), saved.categories.map { it.name })
        assertEquals("the one there is, as it is", known, saved.categories.last())
        assertEquals(listOf("Schnell"), saved.tags.map { it.name })
        val organizers = screen.now(screen.container.organizers.organizers())
        assertEquals(listOf("Abendessen", "Nachtisch"), organizers.categories.map { it.name })
        assertNotEquals("", saved.tags.single().id)
    }

    @Test
    fun `a recipe started by name and left without saving goes again, while one saved stays`() {
        val container = screen.container
        val left = runBlocking { container.recipes.create("Omas Apfelkuchen") }
        val kept = runBlocking { container.recipes.create("Linsensuppe") }
        val editors = ViewModelStore()

        fun fresh(id: String) =
            held(
                editors,
                id,
                EditorViewModel(
                    id,
                    container.recipes,
                    container.organizers,
                    container.photos,
                    Locale.GERMANY,
                    SavedStateHandle(),
                    container.scope,
                ),
            )
        fresh(left)
        val saving = fresh(kept)
        screen.awaitState(saving.state) { !it.isLoading }
        saving.save()
        screen.until { !saving.state.value.isSaving }

        editors.clear()

        screen.until { screen.now(container.recipes.recipe(left)) == null }
        assertEquals("Linsensuppe", screen.now(container.recipes.recipe(kept))?.name)
    }

    /** Keeps [model] in [store], so clearing the store ends it as leaving its page would. */
    private fun <VM : ViewModel> held(store: ViewModelStore, key: String, model: VM): VM {
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") // The factory only ever makes this model.
                override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T = model as T
            }
        ViewModelProvider.create(store, factory)[key, ViewModel::class]
        return model
    }

    private fun open(id: String, saved: SavedStateHandle): EditorViewModel {
        val container = screen.container
        val editor = EditorViewModel(id, container.recipes, container.organizers, container.photos, Locale.GERMANY, saved)
        screen.awaitState(editor.state) { !it.isLoading }
        return editor
    }

    private fun jpeg(): ByteArray {
        val out = ByteArrayOutputStream()
        Bitmap.createBitmap(PHOTO_WIDTH, PHOTO_HEIGHT, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return out.toByteArray()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000L
        const val PHOTO_WIDTH = 64
        const val PHOTO_HEIGHT = 48
        const val QUALITY = 90
    }
}
