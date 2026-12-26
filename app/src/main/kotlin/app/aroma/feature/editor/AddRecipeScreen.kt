package app.aroma.feature.editor

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.ImportInput
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSetup
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.ButtonHeight
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.FieldInset
import app.aroma.ui.components.Fold
import app.aroma.ui.components.Group
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.PillGap
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Segment
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.Unfold
import app.aroma.ui.components.WorkProgress
import app.aroma.ui.components.aiDisclosure
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.shareTip
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import java.io.File
import java.util.UUID

/** [sendsTo] is the AI service that the cook is asked about before the recipe goes there. */
data class AddRecipeUiState(
    val input: String = "",
    val aiAvailable: Boolean = false,
    val photosAvailable: Boolean = false,
    val photos: List<ImportPhoto> = emptyList(),
    val photosNote: PhotosNote? = null,
    val photoError: AromaError? = null,
    val useAi: Boolean = true,
    val translate: Boolean = false,
    val copied: PasteOffer? = null,
    val starting: Boolean = false,
    val import: ImportJob? = null,
    val sendsTo: AiSetup? = null,
) {
    /** Only an AI can read photos, whether or not the cook wants it for links and texts. */
    val usesAi: Boolean get() = (aiAvailable && useAi) || photos.isNotEmpty()

    val isImporting: Boolean get() = starting || (import != null && import.outcome == null)

    val canImport: Boolean
        get() =
            !isImporting &&
                photos.all { it.file != null } &&
                (input.isNotBlank() || (photosAvailable && photos.isNotEmpty()))

    val importError: AromaError? get() = (import?.outcome as? ImportOutcome.Failed)?.error

    /** A copied link is offered while the field has none, and a copied text likewise. */
    val pasteOffer: PasteOffer?
        get() {
            if (isImporting) return null
            val held = ImportInput.of(input)
            return copied?.takeIf { if (it == PasteOffer.Link) held.link == null else held.text.isEmpty() }
        }

    fun with(photo: ImportPhoto): AddRecipeUiState = copy(photos = photos.map { if (it.id == photo.id) photo else it })

    fun without(photo: ImportPhoto): AddRecipeUiState = copy(photos = photos.filter { it.id != photo.id })
}

/** Without a [file] until the photo is ready for the import. */
data class ImportPhoto(val file: File? = null, val id: String = UUID.randomUUID().toString())

/** Enough for a page or two of a cookbook, or both sides of a recipe card. */
const val MAX_IMPORT_PHOTOS = 4

enum class PasteOffer { Link, Text }

/** Of shared photos, only the first few are taken, and none without an AI that reads photos. */
enum class PhotosNote { Unreadable, FirstOnly }

data class AddRecipeActions(
    val onBack: () -> Unit = {},
    val onInputChange: (String) -> Unit = {},
    val onPaste: () -> Unit = {},
    val onOpenApp: (open: () -> Unit) -> Unit = { it() },
    val onAddPhotos: (List<Uri>) -> Unit = {},
    val onRemovePhoto: (ImportPhoto) -> Unit = {},
    val onUseAiChange: (Boolean) -> Unit = {},
    val onTranslateChange: (Boolean) -> Unit = {},
    val onImport: () -> Unit = {},
    val onCancelImport: () -> Unit = {},
    val onAiDisclosed: () -> Unit = {},
    val onAiDeclined: () -> Unit = {},
    val onSetUpAi: () -> Unit = {},
    val onWrite: (String) -> Unit = {},
)

@Composable
internal fun AddRecipeScreen(state: AddRecipeUiState, actions: AddRecipeActions) {
    val photoSources = rememberPhotoSources(MAX_IMPORT_PHOTOS - state.photos.size, actions.onOpenApp, actions.onAddPhotos)
    var naming by rememberSaveable { mutableStateOf(false) }
    DetailPage(
        title = stringResource(R.string.recipes_add),
        onBack = actions.onBack,
        modifier = if (state.isImporting) Modifier.keepScreenOn() else Modifier,
    ) {
        Source(state, actions, photoSources)
        Spacer(Modifier.height(Space.s24))
        ImportAction(state, actions.onImport)
        ImportNote(state, actions.onCancelImport)
        AnimatedVisibility(visible = !state.isImporting, enter = Unfold, exit = Fold) {
            OtherWays(state, photoSources, onWrite = { naming = true }, onSetUpAi = actions.onSetUpAi)
        }
    }
    state.sendsTo?.let { setup ->
        AromaAlertDialog(
            onDismiss = actions.onAiDeclined,
            title = stringResource(R.string.ai_disclose_title),
            text = aiDisclosure(setup),
            confirmLabel = stringResource(R.string.action_continue),
            onConfirm = actions.onAiDisclosed,
        )
    }
    val names = rememberSaveableStateHolder()
    if (naming) {
        // A name typed before "Cancel" is still there when the cook comes back to it.
        names.SaveableStateProvider(NAME) {
            NameDialog(
                title = stringResource(R.string.add_manual),
                onConfirm = actions.onWrite,
                onDismiss = { naming = false },
                confirmLabel = stringResource(R.string.add_create),
                label = stringResource(R.string.editor_name),
                focusOnOpen = true,
            )
        }
    }
}

/** What the recipe is read from: a link, a text, photos or some of each. */
@Composable
private fun Source(state: AddRecipeUiState, actions: AddRecipeActions, photoSources: PhotoSources) {
    val editable = !state.isImporting
    val alpha by animateFloatAsState(if (editable) 1f else RESTING, Motion.state(), label = "importInput")
    Column(Modifier.alpha(alpha)) {
        LabeledTextField(
            value = state.input,
            onValueChange = actions.onInputChange,
            label = null,
            placeholder = stringResource(R.string.add_input_hint),
            singleLine = false,
            enabled = editable,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.padding(horizontal = PageMargin),
        )
        PasteAction(state.pasteOffer, actions.onPaste)
        if (state.photos.isNotEmpty()) {
            PhotoStrip(
                photos = state.photos,
                editable = editable,
                sources = photoSources,
                onRemove = actions.onRemovePhoto,
                modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
            )
        }
        if (editable) PhotosNotes(state)
        if (state.aiAvailable) {
            AnimatedVisibility(visible = editable, enter = Unfold, exit = Fold) { AiOptions(state, actions) }
        }
    }
}

@Composable
private fun PasteAction(offer: PasteOffer?, onPaste: () -> Unit) {
    AnimatedContent(
        targetState = offer,
        transitionSpec = {
            fadeIn(Motion.state()) togetherWith fadeOut(Motion.edge()) using SizeTransform { _, _ -> Motion.state() }
        },
        contentAlignment = Alignment.TopStart,
        label = "pasteOffer",
    ) { shown ->
        if (shown != null) {
            TextAction(
                text = stringResource(if (shown == PasteOffer.Link) R.string.add_paste_link else R.string.add_paste_text),
                onClick = onPaste,
                icon = R.drawable.ic_content_paste,
                modifier = Modifier.padding(horizontal = NoteEdge),
            )
        }
    }
}

@Composable
private fun PhotosNotes(state: AddRecipeUiState) {
    Column {
        state.photosNote?.let { note ->
            Text(
                text =
                    when (note) {
                        PhotosNote.Unreadable -> stringResource(R.string.add_photos_unreadable)
                        PhotosNote.FirstOnly -> pluralStringResource(R.plurals.add_photos_first, MAX_IMPORT_PHOTOS, MAX_IMPORT_PHOTOS)
                    },
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.padding(start = NoteEdge, end = NoteEdge, top = Space.s8).announcesChanges(),
            )
        }
        state.photoError?.let { ErrorNote(it, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16)) }
    }
}

/** Without an AI nothing can be translated, and whether to read with one is no question for photos. */
@Composable
private fun AiOptions(state: AddRecipeUiState, actions: AddRecipeActions) {
    FlowRow(
        Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12),
        horizontalArrangement = Arrangement.spacedBy(PillGap),
    ) {
        if (state.photos.isEmpty()) {
            Segment(
                text = stringResource(R.string.add_ai_title),
                selected = state.useAi,
                onClick = { actions.onUseAiChange(!state.useAi) },
            )
        }
        AnimatedVisibility(visible = state.usesAi, enter = fadeIn(Motion.state()), exit = fadeOut(Motion.edge())) {
            Segment(
                text = stringResource(R.string.add_ai_translate),
                selected = state.translate,
                onClick = { actions.onTranslateChange(!state.translate) },
            )
        }
    }
}

private enum class Action { Tip, Import, Progress }

/** As long as there is nothing to import, a tip stands here: most recipes come in by sharing them from another app. */
@Composable
private fun ImportAction(state: AddRecipeUiState, onImport: () -> Unit) {
    val action =
        when {
            state.isImporting -> Action.Progress
            state.input.isBlank() && state.photos.isEmpty() -> Action.Tip
            else -> Action.Import
        }
    Crossfade(action, Modifier.padding(horizontal = PageMargin), Motion.state(), label = "importAction") { shown ->
        when (shown) {
            Action.Tip -> {
                Text(
                    shareTip(),
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.fillMaxWidth().heightIn(min = ButtonHeight),
                )
            }

            Action.Import -> {
                PrimaryButton(
                    text = stringResource(R.string.add_import),
                    onClick = onImport,
                    enabled = state.canImport,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Action.Progress -> {
                WorkProgress(
                    state.import?.steps.orEmpty(),
                    state.import?.startedAt,
                    stringResource(R.string.import_running),
                    Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ImportNote(state: AddRecipeUiState, onCancel: () -> Unit) {
    val import = state.import
    val error = state.importError
    if (state.isImporting) {
        Column(Modifier.padding(horizontal = NoteEdge)) {
            val withAi = state.usesAi || import?.request?.photos?.isNotEmpty() == true
            Text(
                text = stringResource(if (withAi) R.string.add_progress_ai_hint else R.string.add_progress_hint),
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.padding(top = Space.s12),
            )
            if (import != null) TextAction(stringResource(R.string.add_cancel), onCancel, Modifier.padding(top = Space.s4))
        }
    } else if (error != null) {
        ErrorNote(
            error,
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
            hint = state.nextStep(error)?.let { stringResource(it) },
        )
    }
}

/** Where no recipe was found, an AI may find one, or the cook adds the text to the link. */
@StringRes
private fun AddRecipeUiState.nextStep(error: AromaError): Int? {
    if (error !is AromaError.ImportFailed || error.reason != AromaError.ImportFailed.Reason.NoRecipe || error.detail != null) return null
    val held = ImportInput.of(input)
    return when {
        aiAvailable && !useAi -> R.string.add_retry_with_ai
        held.link != null && held.text.isEmpty() -> R.string.add_retry_with_text
        else -> null
    }
}

/** Without an AI that reads photos, the row for them leads to its settings. */
@Composable
private fun OtherWays(state: AddRecipeUiState, photoSources: PhotoSources, onWrite: () -> Unit, onSetUpAi: () -> Unit) {
    Column(Modifier.padding(horizontal = PageMargin)) {
        Group(stringResource(R.string.add_other_ways)) {
            if (state.photos.isEmpty()) {
                val take = photoSources.take.takeIf { state.photosAvailable }
                SettingsRow(
                    title = stringResource(R.string.add_photos),
                    icon = R.drawable.ic_add_photo_alternate,
                    description = stringResource(if (state.photosAvailable) R.string.add_photos_hint else R.string.add_photos_needs_ai),
                    onClick = if (state.photosAvailable) photoSources.pick else onSetUpAi,
                    trailing = take?.let { { IconButton(R.drawable.ic_photo_camera, stringResource(R.string.add_photos_take), it) } },
                )
                Separator(start = SettingsTextEdge)
            }
            SettingsRow(
                title = stringResource(R.string.add_manual),
                icon = R.drawable.ic_edit,
                description = stringResource(R.string.add_manual_hint),
                onClick = onWrite,
            )
        }
    }
}

private const val NAME = "name"

private const val RESTING = 0.6f

private val NoteEdge = PageMargin + FieldInset
