package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.RestoreMode
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.theme.PageMargin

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
internal fun BackupScreen(state: BackupUiState, actions: BackupActions) {
    var choosingInterval by rememberSaveable { mutableStateOf(false) }
    val busy = state.work != null
    DetailPage(title = stringResource(R.string.settings_backup), onBack = actions.onBack) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            TonalBox(contentPadding = PaddingValues()) {
                // One made by hand counts as much as one Aroma made by itself.
                SettingsRow(
                    title = stringResource(R.string.backup_last),
                    value = state.status.last?.let { dateTime(it) } ?: stringResource(R.string.backup_last_none),
                    description = stringResource(R.string.backup_last_failed).takeIf { state.status.failed },
                    modifier = Modifier.announcesChanges(),
                )
                Separator()
                val exporting = (state.work as? BackupWork.Exporting)?.takeIf { it.total > 0 }
                SettingsRow(
                    title = stringResource(R.string.backup_export),
                    description = exporting?.let { stringResource(R.string.backup_exporting, it.done, it.total) },
                    onClick = actions.onExport.takeIf { !busy },
                    chevron = false,
                    modifier = Modifier.announcesChanges(),
                )
                Separator()
                SettingsRow(
                    title = stringResource(R.string.backup_restore),
                    description = stringResource(R.string.backup_restoring).takeIf { state.work == BackupWork.Restoring },
                    onClick = actions.onPickBackup.takeIf { !busy },
                    chevron = false,
                    modifier = Modifier.announcesChanges(),
                )
            }
            Group(stringResource(R.string.backup_auto)) {
                val auto = state.auto
                val folderState = if (auto.folder == null) R.string.action_choose else R.string.backup_folder_chosen
                SettingsRow(
                    title = stringResource(R.string.backup_folder),
                    value = auto.folderName ?: stringResource(folderState),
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
    state.preview?.let { preview ->
        KeepOrDeleteSheet(
            title = stringResource(R.string.backup_preview_title),
            text = preview.summary(),
            keep =
                DataChoice(R.drawable.ic_done_all, R.string.backup_merge, R.string.backup_merge_hint) {
                    actions.onRestore(RestoreMode.Merge)
                },
            delete =
                DataChoice(R.drawable.ic_refresh, R.string.backup_replace, R.string.backup_replace_hint) {
                    actions.onRestore(RestoreMode.Replace)
                },
            onDismiss = actions.onDismissPreview,
        )
    }
}

@StringRes
private fun BackupInterval.labelRes(): Int =
    when (this) {
        BackupInterval.Off -> R.string.backup_interval_off
        BackupInterval.Daily -> R.string.backup_interval_daily
        BackupInterval.Weekly -> R.string.backup_interval_weekly
    }

@Composable
@ReadOnlyComposable
private fun BackupPreview.summary(): String {
    val made = stringResource(R.string.backup_preview_made, createdAt?.let { dateTime(it) }.orEmpty(), app)
    val holds =
        listOf(
            pluralStringResource(R.plurals.recipe_count, recipes, recipes),
            pluralStringResource(R.plurals.backup_preview_cookbooks, cookbooks, cookbooks),
            pluralStringResource(R.plurals.backup_preview_meals, meals, meals),
            pluralStringResource(R.plurals.backup_preview_lists, shoppingLists, shoppingLists),
        )
    return made + " " + holds.joinToString(", ") + "."
}
