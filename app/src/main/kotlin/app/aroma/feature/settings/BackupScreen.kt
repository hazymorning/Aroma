package app.aroma.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetAction
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

data class BackupActions(
    val onBack: () -> Unit = {},
    val onExport: () -> Unit = {},
    val onPickBackup: () -> Unit = {},
    val onRestore: (RestoreMode) -> Unit = {},
    val onDismissPreview: () -> Unit = {},
    val onPickFolder: () -> Unit = {},
    val onIntervalChange: (BackupInterval) -> Unit = {},
)

@Composable
fun BackupScreen(state: BackupUiState, actions: BackupActions, modifier: Modifier = Modifier) {
    var choosingInterval by rememberSaveable { mutableStateOf(false) }
    val busy = state.work != null
    DetailPage(title = stringResource(R.string.backup_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            // The last backup heads the page, as either kind counts; the settings page shows the same.
            TonalBox(contentPadding = PaddingValues()) {
                SettingsRow(
                    title = stringResource(R.string.backup_last),
                    value = state.status.last?.let { dateTime(it) } ?: stringResource(R.string.backup_last_none),
                    description = stringResource(R.string.backup_last_failed).takeIf { state.status.failed },
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                )
                Separator()
                val exporting = state.work as? BackupWork.Exporting
                SettingsRow(
                    title = stringResource(R.string.backup_export),
                    description = exporting?.takeIf { it.total > 0 }?.let { stringResource(R.string.backup_exporting, it.done, it.total) },
                    onClick = actions.onExport.takeIf { !busy },
                    chevron = false,
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                )
                Separator()
                SettingsRow(
                    title = stringResource(R.string.backup_restore),
                    description = stringResource(R.string.backup_restoring).takeIf { state.work == BackupWork.Restoring },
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
            }
            Note(stringResource(R.string.backup_auto_hint))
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

internal fun BackupInterval.labelRes(): Int =
    when (this) {
        BackupInterval.Off -> R.string.backup_interval_off
        BackupInterval.Daily -> R.string.backup_interval_daily
        BackupInterval.Weekly -> R.string.backup_interval_weekly
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestoreSheet(preview: BackupPreview, onRestore: (RestoreMode) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val made = preview.createdAt?.let { dateTime(it) }.orEmpty()
    val holds =
        listOf(
            pluralStringResource(R.plurals.backup_preview_recipes, preview.recipes, preview.recipes),
            pluralStringResource(R.plurals.backup_preview_cookbooks, preview.cookbooks, preview.cookbooks),
            pluralStringResource(R.plurals.backup_preview_meals, preview.meals, preview.meals),
            pluralStringResource(R.plurals.backup_preview_lists, preview.shoppingLists, preview.shoppingLists),
        ).joinToString(", ")
    val choose = { mode: RestoreMode -> scope.hideThen(sheetState) { onRestore(mode) } }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.backup_preview_title), sheetState = sheetState) {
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
