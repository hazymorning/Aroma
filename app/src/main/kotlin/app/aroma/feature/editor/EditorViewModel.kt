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
import kotlinx.coroutines.CoroutineScope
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

/** Edits [recipeId]; the form is kept in [SavedStateHandle] so edits survive process death. */
class EditorViewModel(
    private val recipeId: String,
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    private val photos: PhotoStore,
    private val locale: Locale,
    private val savedState: SavedStateHandle,
    /**
     * For a recipe just started by name on the add page: where it is deleted again if the editor is left for good
     * without saving, so no recipe of a name alone is left behind. It outlives this view model.
     */
    private val discardUnsaved: CoroutineScope? = null,
) : ViewModel() {
    private var kept = false

    private val mutableState = MutableStateFlow(EditorUiState(isNew = discardUnsaved != null))
    val state: StateFlow<EditorUiState> = mutableState.asStateFlow()

    private val outbox = Channel<Unit>(Channel.BUFFERED)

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
            // Restore unsaved edits after process death instead of the stored recipe.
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

    /** Holds the picked photo until save; [uri] only feeds the preview. */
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
                // Store the photo first so the recipe never points at a missing file.
                val photo = image?.let { photos.save(it) ?: throw AromaError.PhotoUnreadable() }
                recipes.update(RecipeForms.applied(recipe, state.value.form, locale).copy(photo = photo ?: recipe.photo))
            }.onSuccess {
                image = null
                kept = true
                outbox.send(Unit)
            }.onFailure { error -> mutableState.update { it.copy(error = error.toAromaError()) } }
            mutableState.update { it.copy(isSaving = false) }
        }
    }

    override fun onCleared() {
        if (!kept) discardUnsaved?.launch { attempt { recipes.delete(recipeId) } }
    }

    private companion object {
        const val FORM = "form"
        val FormJson = Json { ignoreUnknownKeys = true }
    }
}
