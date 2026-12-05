package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.RestoreMode
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetAction
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import java.time.Instant

data class BackupActions(
    val onBack: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onPickBackup: () -> Unit = {},
    val onRestore: (RestoreMode) -> Unit = {},
    val onDismissPreview: () -> Unit = {},
    val onPickFolder: () -> Unit = {},
    val onIntervalChange: (BackupInterval) -> Unit = {},
)

/**
 * Backups: one by hand into a file of the user's choice, a restore from one after a look at what it
 * holds, and backing up by itself into a folder, daily or weekly, with when it last did. At the end,
 * what a backup is, and what is never in one.
 */
@Composable
fun BackupScreen(state: BackupUiState, actions: BackupActions, modifier: Modifier = Modifier) {
    var choosingInterval by rememberSaveable { mutableStateOf(false) }
    val busy = state.work != null
    DetailPage(title = stringResource(R.string.backup_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            Group(stringResource(R.string.backup_manual), first = true) {
                val exporting = state.work as? BackupWork.Exporting
                SettingsRow(
                    title = stringResource(R.string.backup_export),
                    description =
                        if (exporting != null && exporting.total > 0) {
                            stringResource(R.string.backup_exporting, exporting.done, exporting.total)
                        } else {
                            stringResource(R.string.backup_export_hint)
                        },
                    onClick = actions.onExport.takeIf { !busy },
                    chevron = false,
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                )
                Separator()
                SettingsRow(
                    title = stringResource(R.string.backup_restore),
                    description =
                        stringResource(
                            if (state.work ==
                                BackupWork.Restoring
                            ) {
                                R.string.backup_restoring
                            } else {
                                R.string.backup_restore_hint
                            },
                        ),
                    onClick = actions.onPickBackup.takeIf { !busy },
                    chevron = false,
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                )
            }
            Group(stringResource(R.string.backup_auto)) {
                val auto = state.auto
                SettingsRow(
                    title = stringResource(R.string.backup_folder),
                    value =
                        auto.folderName
                            ?: stringResource(if (auto.folder != null) R.string.backup_folder_chosen else R.string.backup_folder_choose),
                    onClick = actions.onPickFolder,
                )
                Separator()
                SettingsRow(
                    title = stringResource(R.string.backup_interval),
                    value = stringResource(auto.interval.labelRes()),
                    onClick = { choosingInterval = true },
                )
                Separator()
                SettingsRow(
                    title = stringResource(R.string.backup_last),
                    value = auto.lastBackup?.let { lastBackup(it) } ?: stringResource(R.string.backup_last_none),
                    description = stringResource(R.string.backup_last_failed).takeIf { auto.failed },
                )
            }
            Note(stringResource(R.string.backup_auto_hint))
            Note(stringResource(R.string.backup_about))
            Spacer(Modifier.navigationBarsPadding().height(SectionGap))
        }
    }
    if (choosingInterval) {
        ChoiceSheet(
            title = stringResource(R.string.backup_interval),
            options = BackupInterval.entries,
            selected = state.auto.interval,
            optionLabel = { stringResource(it.labelRes()) },
            onSelect = actions.onIntervalChange,
            onDismiss = { choosingInterval = false },
        )
    }
    state.preview?.let { preview -> RestoreSheet(preview, actions.onRestore, actions.onDismissPreview) }
}

@Composable
private fun Group(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = if (first) HeaderGap else SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier = Modifier.padding(top = Space.s12, start = Space.s4, end = Space.s4),
    )
}

/** When the last backup was made, with its day and time as the phone writes them. */
@Composable
private fun lastBackup(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

internal fun BackupInterval.labelRes(): Int =
    when (this) {
        BackupInterval.Off -> R.string.backup_interval_off
        BackupInterval.Daily -> R.string.backup_interval_daily
        BackupInterval.Weekly -> R.string.backup_interval_weekly
    }

/**
 * What the backup the user picked holds, when and by which Aroma it was made, and the two ways to
 * restore it, each saying what it does: merging, or replacing all there is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestoreSheet(preview: BackupPreview, onRestore: (RestoreMode) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val made = preview.createdAt?.let { lastBackup(it) }.orEmpty()
    val holds =
        listOf(
            pluralStringResource(R.plurals.backup_preview_recipes, preview.recipes, preview.recipes),
            pluralStringResource(R.plurals.backup_preview_cookbooks, preview.cookbooks, preview.cookbooks),
            pluralStringResource(R.plurals.backup_preview_meals, preview.meals, preview.meals),
            pluralStringResource(R.plurals.backup_preview_lists, preview.shoppingLists, preview.shoppingLists),
        ).joinToString(", ")
    val choose = { mode: RestoreMode -> scope.hideThen(sheetState) { onRestore(mode) } }
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.backup_preview_title), sheetState = sheetState) {
        Text(
            text = stringResource(R.string.backup_preview_made, made, preview.app) + " " + holds + ".",
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s16),
        )
        SheetAction(icon = R.drawable.ic_done_all, label = stringResource(R.string.backup_merge), onClick = { choose(RestoreMode.Merge) })
        Hint(stringResource(R.string.backup_merge_hint))
        SheetAction(
            icon = R.drawable.ic_refresh,
            label = stringResource(R.string.backup_replace),
            onClick = { choose(RestoreMode.Replace) },
            destructive = true,
        )
        Hint(stringResource(R.string.backup_replace_hint))
        Spacer(Modifier.height(Space.s16))
    }
}

/** What the action above does, under its label. */
@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier = Modifier.padding(start = PageMargin + SheetActionText, end = PageMargin, bottom = Space.s12),
    )
}

/** Where the label of a sheet's action starts: after its glyph and the gap beside it. */
private val SheetActionText = Glyph.control + Space.s16
