package app.aroma.feature.editor

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.ImportInput
import app.aroma.data.AromaError
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.ai.AiSetup
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.BusyRing
import app.aroma.ui.components.ButtonHeight
import app.aroma.ui.components.Card
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.Fold
import app.aroma.ui.components.Group
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TextBox
import app.aroma.ui.components.Unfold
import app.aroma.ui.components.WorkSteps
import app.aroma.ui.components.aiDisclosure
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.components.shareTip
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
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

    /** Photos were shared that only an AI could have read, and nothing else is there to import. */
    val photosNeedAi: Boolean get() = photosNote == PhotosNote.Unreadable && !photosAvailable && input.isBlank()

    /** One tap takes a copied link in and reads it, as long as nothing else is there. */
    val importsCopied: Boolean get() = pasteOffer == PasteOffer.Link && input.isBlank() && photos.isEmpty() && !photosNeedAi

    /** Where no recipe was found, an AI may find one, or the cook adds the text to the link. */
    val nextStep: NextStep?
        get() {
            val error = importError ?: return null
            val reason = (error as? AromaError.ImportFailed)?.reason
            val held = ImportInput.of(input)
            return when {
                reason != Reason.NoRecipe && reason != Reason.PostUnreadable -> NextStep.Retry
                reason == Reason.NoRecipe && aiAvailable && !useAi -> NextStep.AskAi
                held.link == null || held.text.isNotEmpty() -> NextStep.Retry
                pasteOffer == PasteOffer.Text -> NextStep.ReadCopied
                reason == Reason.PostUnreadable -> NextStep.OpenPost
                else -> NextStep.OpenPage
            }
        }

    fun with(photo: ImportPhoto): AddRecipeUiState = copy(photos = photos.map { if (it.id == photo.id) photo else it })

    fun without(photo: ImportPhoto): AddRecipeUiState = copy(photos = photos.filter { it.id != photo.id })
}

/** Without a [file] until the photo is ready for the import. */
data class ImportPhoto(val file: File? = null, val id: String = UUID.randomUUID().toString())

/** Enough for a page or two of a cookbook, or both sides of a recipe card. */
const val MAX_IMPORT_PHOTOS = 4

enum class PasteOffer { Link, Text }

/** What is most likely to help after an import that failed. */
enum class NextStep(
    @param:StringRes val label: Int,
    @param:StringRes val hint: Int? = null,
) {
    Retry(R.string.action_retry),
    AskAi(R.string.add_ai_title, R.string.add_next_ai),
    ReadCopied(R.string.add_import_copied_text, R.string.add_next_copied),
    OpenPost(R.string.add_open_post, R.string.add_next_post),
    OpenPage(R.string.add_open_page, R.string.add_next_text),
}

/** Of shared photos, only the first few are taken, and none without an AI that reads photos. */
enum class PhotosNote { Unreadable, FirstOnly }

data class AddRecipeActions(
    val onBack: () -> Unit = {},
    val onInputChange: (String) -> Unit = {},
    val onPaste: () -> Unit = {},
    val onImportCopied: () -> Unit = {},
    val onOpenApp: (open: () -> Unit) -> Unit = { it() },
    val onAddPhotos: (List<Uri>) -> Unit = {},
    val onRemovePhoto: (ImportPhoto) -> Unit = {},
    val onUseAiChange: (Boolean) -> Unit = {},
    val onTranslateChange: (Boolean) -> Unit = {},
    val onImport: () -> Unit = {},
    val onImportWithAi: () -> Unit = {},
    val onOpenPage: (url: String) -> Unit = {},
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
        titleInBar = LocalWindowLayout.current.shortHeight,
    ) {
        AnimatedContent(state.isImporting, transitionSpec = { fadeThrough() }, label = "importing") { importing ->
            if (importing) {
                Importing(state, actions.onCancelImport)
            } else {
                Column {
                    Source(state, actions, photoSources)
                    ImportAction(state, actions)
                    OtherWays(state, photoSources, onWrite = { naming = true }, onSetUpAi = actions.onSetUpAi)
                }
            }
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
    Column {
        TextBox(
            value = state.input,
            onValueChange = actions.onInputChange,
            placeholder = stringResource(R.string.add_input_hint),
            modifier = Modifier.padding(horizontal = BarMargin),
        ) {
            if (state.photos.isNotEmpty()) {
                PhotoStrip(
                    photos = state.photos,
                    sources = photoSources,
                    onRemove = actions.onRemovePhoto,
                    modifier = Modifier.padding(start = CardPadding, end = CardPadding, bottom = CardPadding),
                )
            }
            PasteAction(state.pasteOffer.takeUnless { state.importsCopied || state.nextStep == NextStep.ReadCopied }, actions.onPaste)
        }
        PhotosNotes(state)
        if (state.aiAvailable) AiOptions(state, actions)
    }
}

@Composable
private fun PasteAction(offer: PasteOffer?, onPaste: () -> Unit) {
    AnimatedContent(
        targetState = offer,
        transitionSpec = { fadeThrough() },
        contentAlignment = Alignment.TopStart,
        label = "pasteOffer",
    ) { shown ->
        if (shown != null) {
            TextAction(
                text = stringResource(if (shown == PasteOffer.Link) R.string.add_paste_link else R.string.add_paste_text),
                onClick = onPaste,
                icon = R.drawable.ic_content_paste,
                modifier = Modifier.padding(start = CardPadding, end = CardPadding, bottom = Space.s8),
            )
        }
    }
}

@Composable
private fun PhotosNotes(state: AddRecipeUiState) {
    val note =
        when (state.photosNote) {
            PhotosNote.Unreadable -> stringResource(R.string.add_photos_unreadable).takeUnless { state.input.isBlank() }
            PhotosNote.FirstOnly -> pluralStringResource(R.plurals.add_photos_first, MAX_IMPORT_PHOTOS, MAX_IMPORT_PHOTOS)
            null -> null
        }
    Column {
        if (note != null) {
            Text(
                note,
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12).announcesChanges(),
            )
        }
        state.photoError?.let { ErrorNote(it, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16)) }
    }
}

/** Without an AI nothing can be translated, and whether to read with one is no question for photos. */
@Composable
private fun AiOptions(state: AddRecipeUiState, actions: AddRecipeActions) {
    Card(Modifier.padding(start = BarMargin, end = BarMargin, top = Space.s12), contentPadding = PaddingValues(vertical = Space.s4)) {
        if (state.photos.isEmpty()) {
            SwitchRow(stringResource(R.string.add_ai_title), state.useAi, actions.onUseAiChange)
        }
        AnimatedVisibility(visible = state.usesAi, enter = Unfold, exit = Fold) {
            Column {
                if (state.photos.isEmpty()) Separator()
                SwitchRow(stringResource(R.string.add_ai_translate), state.translate, actions.onTranslateChange)
            }
        }
    }
}

/** As long as there is nothing to import, a tip stands here: most recipes come in by sharing them from another app. */
@Composable
private fun ImportAction(state: AddRecipeUiState, actions: AddRecipeActions) {
    val error = state.importError
    val next = state.nextStep
    Column(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24), horizontalAlignment = Alignment.CenterHorizontally) {
        if (error != null) {
            val saysWhy = (error as? AromaError.ImportFailed)?.detail != null
            ErrorNote(error, Modifier.padding(bottom = Space.s24), hint = next?.hint?.takeUnless { saysWhy }?.let { stringResource(it) })
        }
        when {
            next != null && next != NextStep.Retry -> {
                PrimaryButton(stringResource(next.label), onClick = { actions.take(next, state.input) }, Modifier.fillMaxWidth())
                TextAction(stringResource(R.string.action_retry), actions.onImport, Modifier.padding(top = Space.s8))
            }

            state.photosNeedAi -> {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = Space.s24).announcesChanges(),
                    verticalArrangement = Arrangement.spacedBy(Space.s4),
                ) {
                    Text(stringResource(R.string.add_photos_unreadable), AromaTheme.type.label)
                    Text(stringResource(R.string.add_photos_share_again), AromaTheme.type.bodySmall)
                }
                PrimaryButton(stringResource(R.string.add_ai_set_up), actions.onSetUpAi, Modifier.fillMaxWidth())
            }

            state.importsCopied -> {
                PrimaryButton(
                    text = stringResource(R.string.add_import_copied),
                    onClick = actions.onImportCopied,
                    icon = R.drawable.ic_content_paste,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.input.isBlank() && state.photos.isEmpty() -> {
                Text(shareTip(), AromaTheme.type.bodySmall, Modifier.fillMaxWidth().heightIn(min = ButtonHeight))
            }

            else -> {
                PrimaryButton(
                    text = stringResource(next?.label ?: R.string.add_import),
                    onClick = actions.onImport,
                    enabled = state.canImport,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun AddRecipeActions.take(step: NextStep, input: String) =
    when (step) {
        NextStep.Retry -> onImport()
        NextStep.AskAi -> onImportWithAi()
        NextStep.ReadCopied -> onImportCopied()
        NextStep.OpenPost, NextStep.OpenPage -> ImportInput.of(input).link?.let(onOpenPage) ?: onImport()
    }

/** While a recipe is read. In a low window the ring stands beside the words. */
@Composable
private fun Importing(state: AddRecipeUiState, onCancel: () -> Unit) {
    if (LocalWindowLayout.current.shortHeight) {
        Row(
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s8),
            horizontalArrangement = Arrangement.spacedBy(Space.s20),
        ) {
            BusyRing(56.dp)
            ImportWords(state, beside = true, onCancel)
        }
    } else {
        Column(
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24),
            verticalArrangement = Arrangement.spacedBy(Space.s24),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BusyRing(160.dp)
            ImportWords(state, beside = false, onCancel)
        }
    }
}

@Composable
private fun ImportWords(state: AddRecipeUiState, beside: Boolean, onCancel: () -> Unit) {
    val import = state.import
    Column(horizontalAlignment = if (beside) Alignment.Start else Alignment.CenterHorizontally) {
        WorkSteps(import?.steps.orEmpty(), import?.startedAt, stringResource(R.string.import_running), beside)
        val withAi = state.usesAi || import?.request?.photos?.isNotEmpty() == true
        Text(
            text = stringResource(if (withAi) R.string.add_progress_ai_hint else R.string.add_progress_hint),
            style = AromaTheme.type.bodySmall,
            textAlign = if (beside) TextAlign.Start else TextAlign.Center,
            modifier = Modifier.widthIn(max = HintWidth).padding(top = Space.s24),
        )
        if (import != null) SecondaryButton(stringResource(R.string.add_cancel), onCancel, Modifier.padding(top = Space.s24))
    }
}

private val HintWidth = 320.dp

/** Without an AI that reads photos, the row for them leads to its settings. */
@Composable
private fun OtherWays(state: AddRecipeUiState, photoSources: PhotoSources, onWrite: () -> Unit, onSetUpAi: () -> Unit) {
    Group(stringResource(R.string.add_other_ways)) {
        if (state.photos.isEmpty()) {
            val take = photoSources.take.takeIf { state.photosAvailable }
            val saysMore = !state.photosAvailable && !state.photosNeedAi
            SettingsRow(
                title = stringResource(R.string.add_photos),
                icon = R.drawable.ic_add_photo_alternate,
                description = stringResource(if (saysMore) R.string.add_photos_needs_ai else R.string.add_photos_hint),
                onClick = if (state.photosAvailable) photoSources.pick else onSetUpAi,
                trailing =
                    take?.let {
                        {
                            IconButton(
                                R.drawable.ic_photo_camera,
                                stringResource(R.string.add_photos_take),
                                onClick = it,
                                modifier = Modifier.onEndMargin(R.drawable.ic_photo_camera).offset(x = (TouchTarget - Glyph.control) / 2),
                            )
                        }
                    },
            )
            Separator()
        }
        SettingsRow(
            title = stringResource(R.string.add_manual),
            icon = R.drawable.ic_edit,
            description = stringResource(R.string.add_manual_hint),
            onClick = onWrite,
        )
    }
}

private const val NAME = "name"
