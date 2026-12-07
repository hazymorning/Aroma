package app.aroma.feature.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.aroma.core.format.SharedLink
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.importer.ImportRequest
import app.aroma.data.repository.RecipeRepository
import app.aroma.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration.Companion.minutes

/**
 * Follows a [RecipeImports] job by id in saved state, so the import and added photos survive process death.
 * [sharedUrl] imports at once, and [shownJob] is an import opened from its notification.
 */
class AddRecipeViewModel(
    private val recipes: RecipeRepository,
    private val imports: RecipeImports,
    private val settings: SettingsRepository,
    private val ai: AiSettings,
    sharedUrl: String?,
    shownJob: String?,
    private val saved: SavedStateHandle,
    sharedText: String? = null,
    sharedPhotos: List<Uri> = emptyList(),
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    /**
     * Any app can share to Aroma, so only a web link imports without a tap, and only while it stays on the phone.
     * Only once, since Android restores the screen with the same link after process death.
     */
    private val importsSharedLink = sharedUrl?.toHttpUrlOrNull() != null && saved.get<Boolean>(SHARED_LINK_IMPORTED) != true

    private val form =
        MutableStateFlow(
            AddRecipeUiState(
                input = sharedText ?: sharedUrl.orEmpty(),
                starting = importsSharedLink,
                photos = saved.get<ArrayList<String>>(PHOTOS).orEmpty().map { ImportPhoto(File(it)) },
            ),
        )

    private val jobId = saved.getStateFlow(FOLLOWED_IMPORT, shownJob)

    /** Collected only while the screen is visible, which tells the import whether to notify. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AddRecipeUiState> =
        combine(form, jobId.flatMapLatest { id -> id?.let { imports.job(UUID.fromString(it)) } ?: flowOf(null) }) { form, job ->
            form.copy(import = job)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), form.value)

    private val outbox = Channel<String>(Channel.BUFFERED)

    /** Ids of hand-created recipes, for opening in the editor. */
    val created: Flow<String> = outbox.receiveAsFlow()

    /** Latest clipboard state from [onClipboardChange]. */
    private var clip: Copied? = null

    /** Copy time of the last pasted clip, which identifies it so it is not offered again. */
    private var pastedClip: Long? = null

    /** Null until the AI settings are first read. */
    private var aiNow: AiSettingsState? = null

    init {
        if (importsSharedLink) saved[SHARED_LINK_IMPORTED] = true
        currentJob()?.request?.let { request ->
            form.update { it.copy(input = listOf(request.url, request.text).filter(String::isNotBlank).joinToString("\n\n")) }
        }
        addPhotos(sharedPhotos)
        viewModelScope.launch {
            val preferences = settings.settings.first()
            onAi(ai.state.first())
            form.update { it.copy(useAi = preferences.importWithAi, translate = preferences.translateImports) }
            // After the preferences load, queue a shared link at once so leaving the screen loses nothing; where the AI or
            // Mealie would read it, a tap first, as an app sharing to Aroma could otherwise spend the user's AI and fill their Mealie.
            if (importsSharedLink) {
                if (goesOut()) {
                    form.update { it.copy(starting = false) }
                } else {
                    // Mealie's link setting may still be loading, so this link never goes to the server.
                    start(serverMayRead = false)
                }
            }
            // No AI can read shared photos, so drop them and tell the user why.
            if (!form.value.photosAvailable && sharedPhotos.isNotEmpty()) setPhotosAside()
            ai.state.collect(::onAi)
        }
    }

    /** Whether an import may leave the phone: read by the AI, or by Mealie where the phone finds no recipe. */
    private fun goesOut(): Boolean = form.value.usesAi || aiNow?.server?.links == true

    /** Photos need an AI that reads images; links and text only need a ready AI. */
    private fun onAi(state: AiSettingsState) {
        aiNow = state
        form.update { it.copy(aiAvailable = state.ready, photosAvailable = state.readsPhotos) }
    }

    fun onInputChange(text: String) = edit { it.copy(input = text) }

    /** Offers a clip until it is pasted, and only while fresh, since an old clip was likely dealt with. */
    fun onClipboardChange(copied: Copied?) {
        clip = copied
        val fresh = copied?.takeIf { it.at != pastedClip && clock() - it.at < FreshClip.inWholeMilliseconds }
        form.update { it.copy(copied = fresh?.let { if (it.isLink) PasteOffer.Link else PasteOffer.Text }) }
    }

    /** Appends [text] after a blank line, so a link and a recipe's text combine in either order. */
    fun paste(text: String) {
        pastedClip = clip?.at
        form.update { it.copy(copied = null) }
        val pasted = text.trim()
        if (pasted.isNotEmpty()) edit { it.copy(input = listOf(it.input.trim(), pasted).filter(String::isNotEmpty).joinToString("\n\n")) }
    }

    fun onNameChange(text: String) = form.update { it.copy(name = text, createError = null) }

    fun setUseAi(enabled: Boolean) {
        edit { it.copy(useAi = enabled) }
        viewModelScope.launch { settings.setImportWithAi(enabled) }
    }

    fun setTranslate(enabled: Boolean) {
        form.update { it.copy(translate = enabled) }
        viewModelScope.launch { settings.setTranslateImports(enabled) }
    }

    /**
     * Adds photos up to the limit, each downscaled in the background.
     * Only a share can bring more, so the screen notes which photos were kept.
     */
    fun addPhotos(uris: List<Uri>) {
        val room = MAX_IMPORT_PHOTOS - form.value.photos.size
        val added = uris.take(room).map { it to ImportPhoto() }
        if (added.isEmpty()) return
        edit { state ->
            state.copy(photos = state.photos + added.map { it.second }, photosNote = PhotosNote.FirstOnly.takeIf { uris.size > room })
        }
        added.forEach { (uri, photo) ->
            viewModelScope.launch {
                val file = imports.preparePhoto(uri)
                var kept = false
                // Drop unreadable photos, and discard files of photos removed while downscaling.
                form.update { state ->
                    kept = file != null && state.photos.any { it.id == photo.id }
                    val photos = state.photos.mapNotNull { if (it.id != photo.id) it else file?.let { ready -> it.copy(file = ready) } }
                    state.copy(photos = photos)
                }
                if (!kept) imports.discard(listOfNotNull(file))
                savePhotos()
            }
        }
    }

    fun removePhoto(photo: ImportPhoto) {
        edit { state -> state.copy(photos = state.photos.filterNot { it.id == photo.id }, photosNote = null) }
        imports.discard(listOfNotNull(photo.file))
        savePhotos()
    }

    fun import() {
        if (form.value.copy(import = currentJob()).canImport) begin()
    }

    /**
     * Holds the first import to a server AI until the user has seen what gets sent.
     * A shared link bypasses [import], whose check would read its early `starting` state as an import under way.
     */
    private fun begin() {
        val setup = aiNow?.takeIf { form.value.usesAi && !it.disclosed }?.setup
        if (setup == null) return start()
        form.update { it.copy(starting = false, sendsTo = setup) }
    }

    fun onAiDisclosed() {
        val setup = aiNow?.setup ?: return
        form.update { it.copy(sendsTo = null) }
        viewModelScope.launch {
            ai.disclose(setup)
            start()
        }
    }

    fun onAiDeclined() = form.update { it.copy(sendsTo = null) }

    fun cancelImport() {
        val id = jobId.value ?: return
        imports.cancel(UUID.fromString(id))
        saved[FOLLOWED_IMPORT] = null
    }

    /** Clears the outcome notification once the screen has shown it. */
    fun onOutcomeShown() {
        jobId.value?.let { imports.shown(UUID.fromString(it)) }
    }

    fun create() {
        val current = form.value
        if (current.name.isBlank() || current.creating || current.starting) return
        viewModelScope.launch {
            form.update { it.copy(creating = true, createError = null) }
            try {
                outbox.send(recipes.create(current.name))
            } catch (error: AromaError) {
                form.update { it.copy(createError = error) }
            }
            form.update { it.copy(creating = false) }
        }
    }

    override fun onCleared() {
        // Started imports have their own copies, so these are safe to delete.
        imports.discard(form.value.photos.mapNotNull { it.file })
    }

    private fun start(serverMayRead: Boolean = true) {
        // The new import has an id only once its photos are copied; until then, follow none rather than the last one.
        saved[FOLLOWED_IMPORT] = null
        val current = form.value
        val input = ImportInput.of(current.input)
        val photos = current.photos.mapNotNull { it.file }
        val request =
            ImportRequest(
                url = SharedLink.clean(input.link.orEmpty()),
                text = input.text,
                useAi = current.aiAvailable && current.useAi,
                translateTo = Locale.getDefault().toLanguageTag().takeIf { current.usesAi && current.translate },
                photos = photos,
                serverMayRead = serverMayRead,
            )
        form.update { it.copy(starting = true, photosNote = null) }
        // UNDISPATCHED queues a photo-less import before returning, so leaving the screen at once loses nothing.
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            saved[FOLLOWED_IMPORT] = imports.start(request).toString()
            form.update { it.copy(starting = false) }
        }
    }

    private fun setPhotosAside() {
        val photos = form.value.photos
        form.update { it.copy(photos = emptyList(), photosNote = PhotosNote.Unreadable) }
        imports.discard(photos.mapNotNull { it.file })
        savePhotos()
    }

    private fun savePhotos() {
        saved[PHOTOS] = ArrayList(form.value.photos.mapNotNull { it.file?.path })
    }

    /** Applies a form change and stops following an ended import, whose outcome no longer applies. */
    private fun edit(change: (AddRecipeUiState) -> AddRecipeUiState) {
        if (currentJob()?.outcome != null) saved[FOLLOWED_IMPORT] = null
        form.update(change)
    }

    private fun currentJob(): ImportJob? = jobId.value?.let { imports.job(UUID.fromString(it)).value }
}

private const val FOLLOWED_IMPORT = "followedImport"
private const val SHARED_LINK_IMPORTED = "sharedLinkImported"
private const val PHOTOS = "photos"

/** Comfortably longer than copying a link elsewhere and coming back to paste it. */
private val FreshClip = 10.minutes
