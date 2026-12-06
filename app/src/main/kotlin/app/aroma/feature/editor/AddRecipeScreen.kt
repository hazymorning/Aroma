package app.aroma.feature.editor

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSetup
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.ButtonHeight
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.FieldInset
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.KeepScreenOn
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PillGap
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SegmentGap
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.aiDisclosure
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import java.io.File
import java.util.UUID

/**
 * [starting] covers the moment before [import] exists, and [import] stays set after it ends.
 * [photosAvailable] means an AI can read photos, and [sendsTo] is set while asking consent to use that AI.
 */
data class AddRecipeUiState(
    val input: String = "",
    val name: String = "",
    val aiAvailable: Boolean = false,
    val photosAvailable: Boolean = false,
    val photos: List<ImportPhoto> = emptyList(),
    val photosNote: PhotosNote? = null,
    val useAi: Boolean = true,
    val translate: Boolean = false,
    val copied: PasteOffer? = null,
    val starting: Boolean = false,
    val creating: Boolean = false,
    val import: ImportJob? = null,
    val createError: AromaError? = null,
    val sendsTo: AiSetup? = null,
) {
    /** Photos always go through AI, whatever the toggle says. */
    val usesAi: Boolean get() = (aiAvailable && useAi) || photos.isNotEmpty()

    val isImporting: Boolean get() = starting || (import != null && import.outcome == null)

    val canImport: Boolean
        get() =
            !isImporting && !creating && photos.all { it.file != null } &&
                (input.isNotBlank() || (photosAvailable && photos.isNotEmpty()))

    val importError: AromaError? get() = (import?.outcome as? ImportOutcome.Failed)?.error

    /** Offers a copied link only when the field has none, and copied text likewise. */
    val pasteOffer: PasteOffer?
        get() {
            if (isImporting) return null
            val held = ImportInput.of(input)
            return copied?.takeIf { if (it == PasteOffer.Link) held.link == null else held.text.isEmpty() }
        }
}

/** [file] is null while the photo is being downscaled. */
data class ImportPhoto(val file: File? = null, val id: String = UUID.randomUUID().toString())

/** Enough for a page or two, or a recipe card's front and back. */
const val MAX_IMPORT_PHOTOS = 4

enum class PasteOffer { Link, Text }

/** Why shared photos were dropped: no AI can read them, or there were more than [MAX_IMPORT_PHOTOS]. */
enum class PhotosNote { Unreadable, FirstOnly }

data class AddRecipeActions(
    val onBack: () -> Unit = {},
    val onInputChange: (String) -> Unit = {},
    val onPaste: () -> Unit = {},
    val onAddPhotos: (List<Uri>) -> Unit = {},
    val onRemovePhoto: (ImportPhoto) -> Unit = {},
    val onUseAiChange: (Boolean) -> Unit = {},
    val onTranslateChange: (Boolean) -> Unit = {},
    val onImport: () -> Unit = {},
    val onCancelImport: () -> Unit = {},
    val onAiDisclosed: () -> Unit = {},
    val onAiDeclined: () -> Unit = {},
    val onSetUpAi: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onCreate: () -> Unit = {},
)

/**
 * While an import runs, its button turns into the progress and the other options hide.
 * The first import that uses a server AI asks for consent first.
 */
@Composable
fun AddRecipeScreen(state: AddRecipeUiState, actions: AddRecipeActions, modifier: Modifier = Modifier) {
    // Keep the screen on so the progress stays visible while the user waits.
    KeepScreenOn(state.isImporting || state.creating)
    val photoSources = rememberPhotoSources(MAX_IMPORT_PHOTOS - state.photos.size, actions.onAddPhotos)
    var naming by rememberSaveable { mutableStateOf(false) }
    DetailPage(title = stringResource(R.string.recipes_add), onBack = actions.onBack, modifier = modifier) {
        ImportForm(state, actions, photoSources)
        AnimatedVisibility(visible = !state.isImporting, enter = Unfold, exit = Fold) {
            OtherWays(
                state,
                photoSources,
                onWrite = { naming = true },
                onSetUpAi = actions.onSetUpAi,
                modifier = Modifier.padding(top = SectionGap),
            )
        }
    }
    state.sendsTo?.let { setup ->
        AromaAlertDialog(
            onDismissRequest = actions.onAiDeclined,
            title = stringResource(R.string.ai_disclose_title),
            text = aiDisclosure(setup),
            confirmLabel = stringResource(R.string.ai_disclose_continue),
            onConfirm = actions.onAiDisclosed,
            dismissLabel = stringResource(R.string.action_cancel),
        )
    }
    if (naming) {
        NameDialog(
            name = state.name,
            onNameChange = actions.onNameChange,
            onCreate = {
                naming = false
                actions.onCreate()
            },
            onDismiss = { naming = false },
        )
    }
}

@Composable
private fun ImportForm(state: AddRecipeUiState, actions: AddRecipeActions, photoSources: PhotoSources) {
    val importing = state.isImporting
    val job = state.import
    val editable = !importing && !state.creating
    val inputAlpha by animateFloatAsState(if (importing) RESTING else 1f, Motion.state(), label = "importInput")
    Column {
        Column(Modifier.alpha(inputAlpha)) {
            // The page's title says what it is for, and the field asks for the rest inside it.
            LabeledTextField(
                value = state.input,
                onValueChange = actions.onInputChange,
                label = null,
                placeholder = stringResource(R.string.add_input_hint),
                singleLine = false,
                enabled = editable,
                // Links are mostly pasted, and autocorrect would only break them.
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                modifier = Modifier.padding(horizontal = PageMargin),
            )
            PasteLink(state.pasteOffer, actions.onPaste)
            if (state.photos.isNotEmpty()) {
                PhotoStrip(
                    photos = state.photos,
                    editable = editable,
                    sources = photoSources,
                    onRemove = actions.onRemovePhoto,
                    modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
                )
            }
            state.photosNote?.takeIf { !importing }?.let { PhotosNoteText(it) }
            if (state.aiAvailable) {
                AnimatedVisibility(visible = !importing, enter = Unfold, exit = Fold) { AiOptions(state, actions) }
            }
        }
        Spacer(Modifier.height(Space.s24))
        // Until there is something to import, the button's place says how most recipes come in instead of standing
        // there greyed out; it takes the same height, so nothing below moves as the button comes.
        val step =
            when {
                importing -> ImportStep.Running
                state.input.isBlank() && state.photos.isEmpty() -> ImportStep.Waiting
                else -> ImportStep.Ready
            }
        Crossfade(step, Modifier.padding(horizontal = PageMargin), Motion.state(), label = "importAction") { shown ->
            when (shown) {
                ImportStep.Running -> {
                    ImportProgress(job, Modifier.fillMaxWidth())
                }

                ImportStep.Waiting -> {
                    Text(
                        stringResource(R.string.share_tip, stringResource(R.string.share_import_label)),
                        style = AromaTheme.type.bodySmall,
                        color = AromaTheme.colors.inkSecondary,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = ButtonHeight),
                    )
                }

                ImportStep.Ready -> {
                    PrimaryButton(
                        text = stringResource(R.string.add_import),
                        onClick = actions.onImport,
                        enabled = state.canImport,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        val error = state.importError
        when {
            importing -> {
                // The request's photos count too, for an import reopened from its notification.
                val withAi = state.usesAi || job?.request?.photos?.isNotEmpty() == true
                Text(
                    text = stringResource(if (withAi) R.string.add_progress_ai_hint else R.string.add_progress_hint),
                    style = AromaTheme.type.bodySmall,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.padding(start = NoteEdge, end = NoteEdge, top = Space.s12),
                )
                if (job != null) {
                    TextAction(
                        text = stringResource(R.string.add_cancel),
                        onClick = actions.onCancelImport,
                        modifier = Modifier.padding(start = NoteEdge, end = NoteEdge, top = Space.s4),
                    )
                }
            }

            error != null -> {
                ErrorNote(
                    error,
                    Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
                    hint = state.nextStep(error)?.let { stringResource(it) },
                )
            }
        }
    }
}

@Composable
private fun PasteLink(offer: PasteOffer?, onPaste: () -> Unit) {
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
private fun PhotosNoteText(note: PhotosNote) {
    Text(
        text =
            when (note) {
                PhotosNote.Unreadable -> stringResource(R.string.add_photos_unreadable)
                PhotosNote.FirstOnly -> pluralStringResource(R.plurals.add_photos_first, MAX_IMPORT_PHOTOS, MAX_IMPORT_PHOTOS)
            },
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier =
            Modifier
                .padding(start = NoteEdge, end = NoteEdge, top = Space.s8)
                .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/** The AI toggle hides while there are photos, since they always use AI; translation requires AI. */
@Composable
private fun AiOptions(state: AddRecipeUiState, actions: AddRecipeActions) {
    FlowRow(
        // Flush with the field's edge, not its text.
        Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12),
        horizontalArrangement = Arrangement.spacedBy(PillGap),
    ) {
        if (state.photos.isEmpty()) {
            Segment(
                text = stringResource(R.string.add_ai_title),
                selected = state.useAi,
                onClick = { actions.onUseAiChange(!state.useAi) },
                filled = true,
            )
        }
        AnimatedVisibility(visible = state.usesAi, enter = fadeIn(Motion.state()), exit = fadeOut(Motion.edge())) {
            Segment(
                text = stringResource(R.string.add_ai_translate),
                selected = state.translate,
                onClick = { actions.onTranslateChange(!state.translate) },
                filled = true,
            )
        }
    }
}

/** What stands under the field: the way in from other apps, the import button, or the import's progress. */
private enum class ImportStep { Waiting, Ready, Running }

/** Retry hint for a no-recipe failure without its own detail: try AI, or add the recipe's text. */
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

/** Photo and manual entry; without a photo-reading AI, the photo row opens the AI settings. */
@Composable
private fun OtherWays(
    state: AddRecipeUiState,
    photoSources: PhotoSources,
    onWrite: () -> Unit,
    onSetUpAi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = PageMargin)) {
        GroupHead(stringResource(R.string.add_other_ways), Modifier.padding(bottom = SectionTitleGap))
        TonalBox(contentPadding = PaddingValues()) {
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
            // Disabled while creating, so a second tap cannot create a duplicate.
            SettingsRow(
                title = stringResource(R.string.add_manual),
                icon = R.drawable.ic_edit,
                description = stringResource(if (state.creating) R.string.add_creating else R.string.add_manual_hint),
                onClick = if (state.creating) null else onWrite,
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            )
        }
        state.createError?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    }
}

/** Asks only for the name; the rest is filled in the editor. */
@Composable
private fun NameDialog(name: String, onNameChange: (String) -> Unit, onCreate: () -> Unit, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    AromaAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.add_manual),
        confirmLabel = stringResource(R.string.add_create),
        onConfirm = onCreate,
        dismissLabel = stringResource(R.string.action_cancel),
        confirmEnabled = name.isNotBlank(),
        content = {
            LabeledTextField(
                value = name,
                onValueChange = onNameChange,
                label = stringResource(R.string.editor_name),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate() }),
                fieldModifier = Modifier.focusRequester(focus),
            )
            LaunchedEffect(focus) { focus.requestFocus() }
        },
    )
}

private val Unfold = expandVertically(Motion.state()) + fadeIn(Motion.state())
private val Fold = shrinkVertically(Motion.state()) + fadeOut(Motion.state())

/** Field alpha during an import: legible but clearly not editable. */
private const val RESTING = 0.6f

/** Notes under the field align with its text, not its edge. */
private val NoteEdge = PageMargin + FieldInset
