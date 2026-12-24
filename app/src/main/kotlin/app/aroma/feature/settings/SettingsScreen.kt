package app.aroma.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.backup.BackupStatus
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.ThemeMode
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncStatus
import app.aroma.data.update.UpdateState
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaSignature
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Group
import app.aroma.ui.components.IconCircle
import app.aroma.ui.components.IconCircleMark
import app.aroma.ui.components.Monogram
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SelectRow
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.emblemSize
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

data class SettingsUiState(
    val app: AppSettings = AppSettings(),
    val recipeCount: Int = 0,
    val dynamicColorAvailable: Boolean = false,
    val language: AppLanguage = AppLanguage.System,
    val version: String = "",
    val update: UpdateState = UpdateState.Unknown,
    val ai: AiSettingsState = AiSettingsState(),
    val backup: BackupStatus = BackupStatus(),
    val sync: SyncStatus = SyncStatus(),
)

data class SettingsActions(
    val onBack: () -> Unit = {},
    val onChange: ((AppSettings) -> AppSettings) -> Unit = {},
    val onCustomizeHome: () -> Unit = {},
    val onLanguageChange: (AppLanguage) -> Unit = {},
    val onOpenOrganizers: () -> Unit = {},
    val onOpenAi: () -> Unit = {},
    val onOpenBackup: () -> Unit = {},
    val onOpenMealie: () -> Unit = {},
    val onOpenPrivacy: () -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onInstallUpdate: (UpdateState.Available) -> Unit = {},
    val onOpenLicenses: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onDeleteAll: () -> Unit = {},
)

private const val AROMA_REPOSITORY = "https://github.com/hazymorning/Aroma"

private enum class SettingsDialog { Name, Theme, Language, Cooking, DeleteAll }

@Composable
internal fun SettingsScreen(state: SettingsUiState, actions: SettingsActions) {
    var open by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    DetailPage(title = stringResource(R.string.settings_title), onBack = actions.onBack) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            Profile(state.app.name, state.recipeCount, onClick = { open = SettingsDialog.Name })
            YourData(state, actions)
            Recipes(state, actions, onOpen = { open = it })
            Look(state, actions, onOpen = { open = it })
            About(state, actions)
            TonalBox(contentPadding = PaddingValues(), modifier = Modifier.padding(top = SectionGap)) {
                SettingsRow(
                    title = stringResource(R.string.settings_delete_all),
                    icon = R.drawable.ic_delete,
                    onClick = { open = SettingsDialog.DeleteAll },
                    chevron = false,
                )
            }
            AromaSignature(
                emblemSize = emblemSize(share = 0.4f, max = 300.dp),
                onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
                onClickLabel = stringResource(R.string.settings_source),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = EndSpace + gestureBar()),
            )
        }
    }
    open?.let { OpenDialog(it, state, actions, onDismiss = { open = null }) }
}

@Composable
private fun OpenDialog(dialog: SettingsDialog, state: SettingsUiState, actions: SettingsActions, onDismiss: () -> Unit) {
    when (dialog) {
        SettingsDialog.Name -> {
            NameDialog(
                title = stringResource(R.string.settings_name_title),
                onConfirm = { name -> actions.onChange { it.copy(name = name) } },
                onDismiss = onDismiss,
                initial = state.app.name.orEmpty(),
                placeholder = stringResource(R.string.settings_name_placeholder),
                hint = stringResource(R.string.settings_name_hint),
                mayBeEmpty = true,
                capitalization = KeyboardCapitalization.Words,
            )
        }

        SettingsDialog.Theme -> {
            ThemeSheet(state, actions, onDismiss)
        }

        SettingsDialog.Language -> {
            LanguageSheet(state.language, actions.onLanguageChange, onDismiss)
        }

        SettingsDialog.Cooking -> {
            CookingSheet(state.app, actions.onChange, onDismiss)
        }

        SettingsDialog.DeleteAll -> {
            DeleteDialog(
                title = stringResource(R.string.settings_delete_all_title),
                text = stringResource(R.string.settings_delete_all_message),
                onDelete = actions.onDeleteAll,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun ThemeSheet(state: SettingsUiState, actions: SettingsActions, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.settings_theme)) {
        Column(Modifier.padding(bottom = Space.s16)) {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    SelectRow(
                        label = stringResource(mode.labelRes()),
                        selected = mode == state.app.themeMode,
                        onSelect = { actions.onChange { it.copy(themeMode = mode) } },
                    )
                }
            }
            if (state.dynamicColorAvailable) {
                Separator(Modifier.padding(vertical = Space.s8))
                SwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    checked = state.app.dynamicColor,
                    onCheckedChange = { on -> actions.onChange { it.copy(dynamicColor = on) } },
                    onSheet = true,
                )
            }
        }
    }
}

@Composable
private fun LanguageSheet(language: AppLanguage, onChange: (AppLanguage) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf<AppLanguage?>(null) }
    ChoiceSheet(
        title = stringResource(R.string.settings_language),
        options = AppLanguage.entries,
        selected = chosen ?: language,
        optionLabel = { stringResource(it.labelRes()) },
        onSelect = { chosen = it },
        onDismiss = {
            onDismiss()
            chosen?.let(onChange)
        },
    )
}

/** Says what a name is for until there is one, then how many recipes there are, but never none. */
@Composable
private fun Profile(name: String?, recipes: Int, onClick: () -> Unit) {
    val colors = AromaTheme.colors
    val type = AromaTheme.type
    TonalBox(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Monogram(name, size = 56.dp, style = type.monogramLarge)
            Column(Modifier.weight(1f).padding(start = Space.s16), verticalArrangement = Arrangement.spacedBy(Space.s4)) {
                if (name == null) {
                    Text(
                        text = stringResource(R.string.settings_name_add),
                        style = type.feature.copy(hyphens = Hyphens.None),
                        color = colors.accent,
                        maxLines = 2,
                    )
                    Text(stringResource(R.string.settings_name_reason), style = type.meta)
                } else {
                    Text(name, style = type.feature, maxLines = 1)
                    if (recipes > 0) Text(pluralStringResource(R.plurals.settings_recipes_here, recipes, recipes), style = type.meta)
                }
            }
            Icon(
                painterResource(R.drawable.ic_edit),
                contentDescription = stringResource(R.string.settings_name_title),
                tint = colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

@Composable
private fun YourData(state: SettingsUiState, actions: SettingsActions) {
    Group(stringResource(R.string.settings_your_data)) {
        StatusRow(
            icon = R.drawable.ic_archive,
            title = stringResource(R.string.settings_backup),
            status = backupStatus(state.backup),
            warning = state.backup.failed,
            onClick = actions.onOpenBackup,
        )
        Separator(start = StatusTextEdge)
        StatusRow(
            icon = R.drawable.ic_sync,
            title = stringResource(R.string.settings_mealie),
            status = syncStatus(state.sync),
            warning = state.sync.account != null && state.sync.hasSyncWarning(),
            onClick = actions.onOpenMealie,
        )
        Separator(start = StatusTextEdge)
        StatusRow(
            icon = R.drawable.ic_shield,
            title = stringResource(R.string.settings_privacy),
            status = stringResource(R.string.settings_privacy_status),
            warning = false,
            onClick = actions.onOpenPrivacy,
        )
    }
}

@Composable
private fun StatusRow(
    @DrawableRes icon: Int,
    title: String,
    status: String,
    warning: Boolean,
    onClick: () -> Unit,
) {
    val colors = AromaTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = BoxPadding, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconCircleMark(icon)
        Column(Modifier.weight(1f).padding(start = Space.s16)) {
            Text(title, style = AromaTheme.type.body)
            Text(status, style = AromaTheme.type.meta, color = if (warning) colors.error else colors.inkSecondary, maxLines = 1)
        }
        DecorativeIcon(R.drawable.ic_chevron_right, colors.inkSecondary)
    }
}

private val StatusTextEdge = BoxPadding + IconCircle + Space.s16

@Composable
@ReadOnlyComposable
private fun backupStatus(backup: BackupStatus): String =
    when {
        backup.failed -> stringResource(R.string.settings_backup_failed)
        backup.last != null -> stringResource(R.string.settings_backup_last, dateTime(backup.last))
        else -> stringResource(R.string.settings_backup_none)
    }

@Composable
@ReadOnlyComposable
private fun syncStatus(sync: SyncStatus): String {
    val pause = sync.progress?.pause
    return when {
        sync.account == null -> stringResource(R.string.settings_mealie_off)
        pause?.resumesAutomatically == true -> stringResource(R.string.mealie_sync_waiting)
        pause != null -> stringResource(R.string.mealie_sync_paused)
        sync.running -> stringResource(R.string.settings_mealie_syncing)
        sync.progress != null -> stringResource(R.string.mealie_sync_waiting)
        sync.failure != null -> stringResource(R.string.settings_mealie_failed)
        sync.lastSynced != null -> stringResource(R.string.settings_mealie_synced, dateTime(sync.lastSynced))
        else -> stringResource(R.string.settings_mealie_connected)
    }
}

private fun SyncStatus.hasSyncWarning(): Boolean {
    val pause = progress?.pause
    return if (pause != null) pause != SyncPause.Manual && !pause.resumesAutomatically else progress == null && failure != null
}

@Composable
private fun Recipes(state: SettingsUiState, actions: SettingsActions, onOpen: (SettingsDialog) -> Unit) {
    Group(stringResource(R.string.nav_recipes)) {
        SettingsRow(
            title = stringResource(R.string.settings_ai),
            icon = R.drawable.ic_sparkle,
            value = state.ai.summary(),
            onClick = actions.onOpenAi,
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.settings_cooking),
            icon = R.drawable.ic_cooking,
            onClick = { onOpen(SettingsDialog.Cooking) },
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.organizers_title),
            icon = R.drawable.ic_tag,
            onClick = actions.onOpenOrganizers,
        )
        Separator(start = SettingsTextEdge)
        SwitchRow(
            title = stringResource(R.string.settings_offer_shopping),
            icon = R.drawable.ic_basket_add,
            checked = state.app.offerShopping,
            onCheckedChange = { on -> actions.onChange { it.copy(offerShopping = on) } },
        )
    }
}

@Composable
private fun Look(state: SettingsUiState, actions: SettingsActions, onOpen: (SettingsDialog) -> Unit) {
    Group(stringResource(R.string.settings_look)) {
        SettingsRow(
            title = stringResource(R.string.home_customize),
            icon = R.drawable.ic_home,
            onClick = actions.onCustomizeHome,
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.settings_theme),
            icon = R.drawable.ic_contrast,
            value = stringResource(state.app.themeMode.labelRes()),
            onClick = { onOpen(SettingsDialog.Theme) },
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.settings_language),
            icon = R.drawable.ic_globe,
            value = stringResource(state.language.labelRes()),
            onClick = { onOpen(SettingsDialog.Language) },
        )
    }
}

@Composable
private fun About(state: SettingsUiState, actions: SettingsActions) {
    Group(stringResource(R.string.settings_about)) {
        UpdateRow(state, actions)
        Separator(start = SettingsTextEdge)
        SwitchRow(
            title = stringResource(R.string.settings_updates_at_start),
            icon = R.drawable.ic_update,
            checked = state.app.checkUpdatesAtStart,
            onCheckedChange = { on -> actions.onChange { it.copy(checkUpdatesAtStart = on) } },
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.settings_source),
            icon = R.drawable.ic_code,
            value = stringResource(R.string.settings_source_place),
            onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
            chevron = false,
            trailing = { DecorativeIcon(R.drawable.ic_arrow_up_right, AromaTheme.colors.inkSecondary) },
        )
        Separator(start = SettingsTextEdge)
        SettingsRow(
            title = stringResource(R.string.settings_licenses),
            icon = R.drawable.ic_document,
            onClick = actions.onOpenLicenses,
        )
    }
}

/** A tap looks for an update, and one that was found gets a button that downloads and installs it. */
@Composable
private fun UpdateRow(state: SettingsUiState, actions: SettingsActions) {
    val update = state.update
    val status =
        when (update) {
            UpdateState.Unknown -> null
            UpdateState.Checking -> stringResource(R.string.settings_updates_checking)
            UpdateState.Current -> stringResource(R.string.settings_updates_current)
            UpdateState.Failed -> stringResource(R.string.settings_updates_failed)
            is UpdateState.Available -> stringResource(R.string.settings_updates_available, update.version)
            is UpdateState.Downloading -> stringResource(R.string.settings_updates_downloading, update.update.version, update.percent)
        }
    val canCheck = update == UpdateState.Unknown || update == UpdateState.Current || update == UpdateState.Failed
    val install = stringResource(R.string.settings_updates_install)
    SettingsRow(
        title = stringResource(R.string.settings_version),
        icon = R.drawable.ic_info,
        value = state.version.takeIf { update !is UpdateState.Available },
        description = status,
        onClick = actions.onCheckForUpdates.takeIf { canCheck },
        chevron = false,
        modifier = Modifier.announcesChanges(),
        trailing =
            (update as? UpdateState.Available)?.let { found ->
                { SecondaryButton(install, onClick = { actions.onInstallUpdate(found) }, compact = true) }
            },
    )
}

private val UpdateState.Downloading.percent: Int
    get() = (progress * 100).toInt()

@StringRes
private fun ThemeMode.labelRes(): Int =
    when (this) {
        ThemeMode.System -> R.string.settings_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    }

@StringRes
private fun AppLanguage.labelRes(): Int =
    when (this) {
        AppLanguage.System -> R.string.settings_system
        AppLanguage.German -> R.string.settings_language_german
        AppLanguage.English -> R.string.settings_language_english
    }

@Composable
private fun gestureBar(): Dp {
    val density = LocalDensity.current
    val bar = WindowInsets.navigationBars.getBottom(density) - WindowInsets.tappableElement.getBottom(density)
    return with(density) { bar.coerceAtLeast(0).toDp() }
}
