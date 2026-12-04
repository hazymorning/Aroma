package app.aroma.feature.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.attempt
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.toAromaError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.Locale

/** Edits the recipe [recipeId]; what is typed is kept with the screen, so it survives Android ending the app. */
class EditorViewModel(
    private val recipeId: String,
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    private val photos: PhotoStore,
    private val locale: Locale,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val mutableState = MutableStateFlow(EditorUiState())
    val state: StateFlow<EditorUiState> = mutableState.asStateFlow()

    private val outbox = Channel<Unit>(Channel.BUFFERED)

    /** Says the recipe is saved. */
    val saved: Flow<Unit> = outbox.receiveAsFlow()

    private var original: Recipe? = null
    private var image: ByteArray? = null

    init {
        load()
        viewModelScope.launch {
            organizers.organizers().collect { all ->
                mutableState.update { it.copy(allCategories = all.categories, allTags = all.tags) }
            }
        }
    }

    fun load() =
        viewModelScope.launch {
            mutableState.update { it.copy(isLoading = true, error = null) }
            val recipe = recipes.get(recipeId)
            if (recipe == null) {
                mutableState.update { it.copy(isLoading = false, error = AromaError.NotFound()) }
                return@launch
            }
            original = recipe
            // Changes made before Android ended the app come back instead of the recipe as it is kept.
            val edited =
                savedState
                    .get<String>(
                        FORM,
                    )?.let { runCatching { FormJson.decodeFromString(EditorForm.serializer(), it) }.getOrNull() }
            mutableState.update {
                it.copy(form = edited ?: RecipeForms.formFrom(recipe, locale), currentImage = recipe.photo, isLoading = false)
            }
        }

    fun update(change: (EditorForm) -> EditorForm) {
        val form = mutableState.updateAndGet { it.copy(form = change(it.form), error = null) }.form
        savedState[FORM] = FormJson.encodeToString(EditorForm.serializer(), form)
    }

    /** Takes [bytes], the photo picked at [uri], to keep as the recipe's photo when it is saved. */
    fun setImage(uri: Uri, bytes: ByteArray) {
        image = bytes
        mutableState.update { it.copy(newImage = uri) }
    }

    fun save() {
        val recipe = original ?: return
        if (state.value.isSaving) return
        viewModelScope.launch {
            mutableState.update { it.copy(isSaving = true, error = null) }
            attempt {
                // The photo is kept first: a recipe saved with a photo that is not there would show none.
                val photo = image?.let { photos.save(it) ?: throw AromaError.PhotoUnreadable() }
                recipes.update(RecipeForms.applied(recipe, state.value.form, locale).copy(photo = photo ?: recipe.photo))
            }.onSuccess {
                image = null
                outbox.send(Unit)
            }.onFailure { error -> mutableState.update { it.copy(error = error.toAromaError()) } }
            mutableState.update { it.copy(isSaving = false) }
        }
    }

    private companion object {
        const val FORM = "form"
        val FormJson = Json { ignoreUnknownKeys = true }
    }
}
