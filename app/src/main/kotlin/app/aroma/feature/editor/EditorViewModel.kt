package app.aroma.feature.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.TolerantJson
import app.aroma.data.attempt
import app.aroma.data.backup.Documents
import app.aroma.data.importer.MAX_RECIPE
import app.aroma.data.onError
import app.aroma.data.photo.PhotoStore
import app.aroma.data.repository.OrganizerRepository
import app.aroma.data.repository.RecipeRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data object RecipeSaved

/** A recipe begun with [newName] is only stored once the cook saves it. */
class EditorViewModel(
    private val recipeId: String,
    newName: String?,
    private val recipes: RecipeRepository,
    organizers: OrganizerRepository,
    private val photos: PhotoStore,
    private val documents: Documents,
    private val locale: Locale,
    private val saved: SavedStateHandle,
) : AromaViewModel<RecipeSaved>() {
    private val begun = newName?.let { Recipe(recipeId, name = it) }
    private val mutableState = MutableStateFlow(EditorUiState(isNew = begun != null))
    val state: StateFlow<EditorUiState> =
        mutableState.fedBy(
            organizers.organizers().onEach { all ->
                mutableState.update { it.copy(allCategories = all.categories, allTags = all.tags) }
            },
        )

    private var opened: EditorForm? = null

    init {
        load()
    }

    fun load() {
        mutableState.update { it.copy(isLoading = true, loadError = null) }
        viewModelScope.launch {
            attempt { unsaved() ?: stored().let { it to it } }
                .onSuccess { (before, form) ->
                    opened = before
                    mutableState.update { it.copy(form = form, isChanged = form.written() != before.written(), isLoading = false) }
                }.onError { error -> mutableState.update { it.copy(isLoading = false, loadError = error) } }
        }
    }

    /** What the cook wrote before Android closed Aroma in the background. */
    private fun unsaved(): Pair<EditorForm, EditorForm>? =
        saved.get<String>(FORMS)?.let { runCatching { TolerantJson.decodeFromString<Pair<EditorForm, EditorForm>>(it) }.getOrNull() }

    private suspend fun stored(): EditorForm = (recipes.get(recipeId) ?: begun ?: throw AromaError.NotFound()).toForm(locale)

    fun update(change: (EditorForm) -> EditorForm) {
        val before = opened ?: return
        val form =
            mutableState
                .updateAndGet { state ->
                    val changed = change(state.form)
                    state.copy(form = changed, isChanged = changed.written() != before.written(), saveError = null)
                }.form
        saved[FORMS] = TolerantJson.encodeToString(before to form).takeIf { it.length <= 2 * MAX_RECIPE }
    }

    fun setPhoto(uri: Uri) {
        mutableState.update { it.copy(isSaving = true, photoError = null) }
        viewModelScope.launch {
            mutableState.first { !it.isLoading }
            attempt { photos.save { documents.read(uri) } ?: throw AromaError.PhotoUnreadable() }
                .onSuccess { photo -> update { it.copy(photo = photo) } }
                .onError { error -> mutableState.update { it.copy(photoError = error) } }
            mutableState.update { it.copy(isSaving = false) }
        }
    }

    fun save() {
        val before = opened ?: return
        if (mutableState.value.isSaving) return
        mutableState.update { it.copy(isSaving = true, saveError = null) }
        viewModelScope.launch {
            attempt { store(before, mutableState.value.form) }
                .onSuccess { send(RecipeSaved) }
                .onError { error -> mutableState.update { it.copy(isSaving = false, saveError = error) } }
        }
    }

    private suspend fun store(before: EditorForm, form: EditorForm) {
        val picked = form.photo?.takeIf { it != before.photo }
        if (picked != null && !withContext(Dispatchers.IO) { photos.has(picked, PhotoSize.Full) }) {
            update { it.copy(photo = before.photo) }
            throw AromaError.PhotoUnreadable()
        }
        if (begun != null && recipes.get(recipeId) == null) {
            recipes.add(begun.edited(before, form, locale), recipeId)
        } else {
            recipes.change(recipeId) { it.edited(before, form, locale) }
        }
    }

    private companion object {
        const val FORMS = "forms"
    }
}
