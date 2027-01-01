package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.core.format.SEPARATOR
import app.aroma.data.backup.BackupInterval
import app.aroma.data.backup.BackupPreview
import app.aroma.data.backup.RestoreMode
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.Card
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.Group
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressLine
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetTop
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.scrollsInSheet
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap

data class BackupActions(
    val onBack: (() -> Unit)? = {},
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
    TopicPage(SettingsTopic.Backup, actions.onBack) {
        LastBackup(state, actions)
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
        SmallNote(stringResource(R.string.backup_auto_hint), Modifier.padding(top = Space.s12))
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
    state.preview?.let { RestoreSheet(it, actions.onRestore, actions.onDismissPreview) }
}

/** One made by hand counts as much as one Aroma made by itself. */
@Composable
private fun LastBackup(state: BackupUiState, actions: BackupActions) {
    val exporting = state.work as? BackupWork.Exporting
    val restoring = state.work == BackupWork.Restoring
    StatusCard(
        title = stringResource(R.string.backup_last),
        status = state.status.last?.let { dateTime(it) } ?: stringResource(R.string.backup_last_none),
        problem = stringResource(R.string.backup_last_failed).takeIf { state.status.failed },
    ) {
        if (exporting != null && exporting.total > 0) {
            ProgressLine({ exporting.done / exporting.total.toFloat() }, Modifier.fillMaxWidth().padding(top = Space.s24))
            Text(
                stringResource(R.string.backup_exporting, exporting.done, exporting.total),
                AromaTheme.type.meta,
                Modifier.padding(top = Space.s8).announcesChanges(),
            )
        }
        PrimaryButton(
            text = stringResource(R.string.backup_export),
            onClick = actions.onExport,
            enabled = !restoring,
            loading = exporting != null,
            modifier = Modifier.fillMaxWidth().padding(top = Space.s24),
        )
        SecondaryButton(
            text = stringResource(if (restoring) R.string.backup_restoring else R.string.backup_restore),
            onClick = actions.onPickBackup,
            enabled = state.work == null,
            modifier = Modifier.fillMaxWidth().padding(top = Space.s8).announcesChanges(),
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
private fun RestoreSheet(backup: BackupPreview, onRestore: (RestoreMode) -> Unit, onDismiss: () -> Unit) {
    var replacing by rememberSaveable { mutableStateOf(false) }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.backup_preview_title)) { hideThen ->
        val restore = { mode: RestoreMode ->
            hideThen {
                onRestore(mode)
                onDismiss()
            }
        }
        Column(Modifier.scrollsInSheet().padding(top = SheetTop, bottom = Space.s16)) {
            Card(Modifier.fillMaxWidth().padding(start = BarMargin, end = BarMargin, bottom = Space.s12)) {
                backup.createdAt?.let {
                    Text(stringResource(R.string.backup_preview_made), AromaTheme.type.bodySmall)
                    Text(dateTime(it), AromaTheme.type.section, Modifier.padding(top = SubtitleGap, bottom = Space.s8))
                }
                Text(backup.contents(), AromaTheme.type.bodySmall)
            }
            DataChoice(R.drawable.ic_add, R.string.backup_merge, R.string.backup_merge_hint) { restore(RestoreMode.Merge) }
            DeletingChoice(R.string.backup_replace, R.string.backup_replace_hint) { replacing = true }
        }
        if (replacing) {
            DeleteDialog(
                title = stringResource(R.string.backup_replace_title),
                text =
                    listOfNotNull(
                        stringResource(R.string.backup_replace_deletes),
                        backup.createdAt?.let { stringResource(R.string.backup_replace_brings, dateWithYear(it)) },
                    ).joinToString(" "),
                onDelete = { restore(RestoreMode.Replace) },
                onDismiss = { replacing = false },
                confirmLabel = stringResource(R.string.backup_replace),
            )
        }
    }
}

/** "48 recipes · 3 cookbooks". Only the recipes are counted even where there are none, so that an empty backup says so. */
@Composable
@ReadOnlyComposable
private fun BackupPreview.contents(): String {
    val counts =
        listOf(
            R.plurals.recipe_count to recipes,
            R.plurals.backup_preview_cookbooks to cookbooks,
            R.plurals.backup_preview_meals to meals,
            R.plurals.backup_preview_lists to shoppingLists,
        )
    return counts
        .filter { (kind, count) -> count > 0 || kind == R.plurals.recipe_count }
        .map { (kind, count) -> pluralStringResource(kind, count, count).replace(' ', NO_BREAK_SPACE) }
        .joinToString(SEPARATOR)
}
