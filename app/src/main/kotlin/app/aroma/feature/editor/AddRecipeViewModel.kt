package app.aroma.feature.editor

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.LaunchRequest
import app.aroma.core.format.ImportInput
import app.aroma.core.format.SharedLink
import app.aroma.data.ai.AiSettings
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.attempt
import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.MAX_RECIPE
import app.aroma.data.onError
import app.aroma.data.settings.SettingsRepository
import app.aroma.ui.AromaViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.minutes

class AddRecipeViewModel(
    private val imports: RecipeImports,
    private val settings: SettingsRepository,
    private val ai: AiSettings,
    private val saved: SavedStateHandle,
    sharedUrl: String?,
    shared: LaunchRequest.Shared?,
    shownImport: String?,
) : AromaViewModel<Nothing>() {
    private val followed = saved.getStateFlow(FOLLOWED_IMPORT, shownImport)

    private val form =
        MutableStateFlow(
            AddRecipeUiState(
                input = saved[INPUT] ?: shared?.text ?: sharedUrl ?: job()?.request?.let { together(it.url, it.text) }.orEmpty(),
                photos = saved.get<ArrayList<String>>(PHOTOS).orEmpty().map { ImportPhoto(File(it)) },
                starting = sharedUrl?.toHttpUrlOrNull() != null && saved.get<Boolean>(SHARED_LINK_IMPORTED) != true,
            ),
        )

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AddRecipeUiState> =
        combine(
            form.fedBy(ai.state.onEach(::onAi)),
            followed.flatMapLatest { it?.let(imports::job) ?: flowOf(null) },
        ) { form, job -> form.copy(import = job) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), form.value.copy(import = job()))

    private var aiNow: AiSettingsState? = null
    private var clip: Copied? = null
    private var pastedAt: Long? = null

    init {
        save()
        change {
            followed.value?.let { imports.recall(it) }
            val preferences = settings.settings.first()
            onAi(ai.state.first())
            form.update { it.copy(useAi = preferences.importWithAi, translate = preferences.translateImports) }
            if (form.value.starting) importSharedLink()
            if (shared != null && shared.photos.isNotEmpty()) {
                if (form.value.photosAvailable) addPhotos(shared.photos) else form.update { it.copy(photosNote = PhotosNote.Unreadable) }
            }
        }
    }

    /**
     * Any app can share a link, so without a tap it is only read on the phone: never by the AI, which may cost the cook
     * something, and never by Mealie, which would keep what it finds.
     */
    private fun importSharedLink() {
        saved[SHARED_LINK_IMPORTED] = true
        if (form.value.usesAi || aiNow?.server?.links == true) {
            form.update { it.copy(starting = false) }
        } else {
            start(serverMayRead = false)
        }
    }

    private fun onAi(state: AiSettingsState) {
        aiNow = state
        form.update { it.copy(aiAvailable = state.ready, photosAvailable = state.readsPhotos) }
    }

    fun onInputChange(text: String) = edit { it.copy(input = text) }

    /** What was copied is offered until it is pasted, but not for long: later the cook has most likely dealt with it. */
    fun onClipboardChange(copied: Copied?) {
        clip = copied
        val fresh = copied?.takeIf { it.at != pastedAt && System.currentTimeMillis() - it.at < FreshClip.inWholeMilliseconds }
        form.update { it.copy(copied = fresh?.let { if (it.isLink) PasteOffer.Link else PasteOffer.Text }) }
    }

    /** A link and the text of its recipe go together, in either order. */
    fun paste(text: String) {
        pastedAt = clip?.at
        form.update { it.copy(copied = null) }
        if (text.isNotBlank()) edit { it.copy(input = together(it.input, text)) }
    }

    fun setUseAi(enabled: Boolean) {
        edit { it.copy(useAi = enabled) }
        change { settings.change { it.copy(importWithAi = enabled) } }
    }

    fun setTranslate(enabled: Boolean) {
        form.update { it.copy(translate = enabled) }
        change { settings.change { it.copy(translateImports = enabled) } }
    }

    fun addPhotos(uris: List<Uri>) {
        val room = MAX_IMPORT_PHOTOS - form.value.photos.size
        val added = uris.take(room).associateBy { ImportPhoto() }
        edit { state ->
            val note = PhotosNote.FirstOnly.takeIf { uris.size > room }
            state.copy(photos = state.photos + added.keys, photosNote = note, photoError = null)
        }
        added.forEach { (photo, uri) ->
            viewModelScope.launch {
                attempt { imports.preparePhoto(uri) }
                    .onSuccess { file -> edit { it.with(photo.copy(file = file)) } }
                    .onError { error -> edit { it.without(photo).copy(photoError = error) } }
            }
        }
    }

    fun removePhoto(photo: ImportPhoto) {
        edit { it.without(photo).copy(photosNote = null, photoError = null) }
        imports.discard(listOfNotNull(photo.file))
    }

    /** Before the first import with an AI service the cook is told what goes there. */
    fun import() {
        if (!form.value.copy(import = job()).canImport) return
        val setup = aiNow?.takeIf { form.value.usesAi && !it.disclosed }?.setup
        if (setup == null) start() else form.update { it.copy(sendsTo = setup) }
    }

    fun onAiDisclosed() {
        val setup = form.value.sendsTo ?: return
        form.update { it.copy(sendsTo = null) }
        start()
        change { ai.disclose(setup) }
    }

    fun onAiDeclined() = form.update { it.copy(sendsTo = null) }

    private fun start(serverMayRead: Boolean = true) {
        val now = form.value
        val input = ImportInput.of(now.input)
        val request =
            ImportRequest(
                url = SharedLink.clean(input.link.orEmpty()),
                text = input.text,
                useAi = now.aiAvailable && now.useAi,
                translateTo = Locale.getDefault().toLanguageTag().takeIf { now.usesAi && now.translate },
                photos = now.photos.mapNotNull { it.file },
                serverMayRead = serverMayRead,
            )
        saved[FOLLOWED_IMPORT] = imports.start(request)
        form.update { it.copy(starting = false, photosNote = null, photoError = null) }
    }

    fun cancelImport() {
        followed.value?.let(imports::cancel)
        saved[FOLLOWED_IMPORT] = null
    }

    fun onOutcomeShown() {
        followed.value?.let(imports::shown)
    }

    override fun onCleared() = imports.discard(form.value.photos.mapNotNull { it.file })

    /** How the last import ended no longer counts once the cook changes something. */
    private fun edit(change: (AddRecipeUiState) -> AddRecipeUiState) {
        if (job()?.outcome != null) saved[FOLLOWED_IMPORT] = null
        form.update(change)
        save()
    }

    private fun save() {
        saved[INPUT] = form.value.input.take(MAX_RECIPE)
        saved[PHOTOS] = ArrayList(form.value.photos.mapNotNull { it.file?.path })
    }

    private fun job(): ImportJob? = followed.value?.let { imports.job(it).value }
}

private fun together(vararg parts: String): String = parts.map(String::trim).filter(String::isNotEmpty).joinToString("\n\n")

private const val FOLLOWED_IMPORT = "followedImport"
private const val SHARED_LINK_IMPORTED = "sharedLinkImported"
private const val INPUT = "input"
private const val PHOTOS = "photos"

private val FreshClip = 10.minutes
