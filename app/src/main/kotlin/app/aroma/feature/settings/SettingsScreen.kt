package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.backup.BackupStatus
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.ThemeMode
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncStatus
import app.aroma.data.update.UpdateState
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaSignature
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Group
import app.aroma.ui.components.NameDialog
import app.aroma.ui.components.Panes
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SelectRow
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.emblemSize
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.initialOf
import app.aroma.ui.components.onEndMargin
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.scrollsInSheet
import app.aroma.ui.components.surface
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Radius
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
    val onOpen: (SettingsTopic) -> Unit = {},
    val onChange: ((AppSettings) -> AppSettings) -> Unit = {},
    val onCustomizeHome: () -> Unit = {},
    val onLanguageChange: (AppLanguage) -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onInstallUpdate: (UpdateState.Available) -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onDeleteAll: () -> Unit = {},
)

private const val AROMA_REPOSITORY = "https://github.com/hazymorning/Aroma"

private enum class SettingsDialog { Name, Theme, Language, Cooking, DeleteAll }

/** Where the window has room for both, the [page] of the topic that is [open] stands beside the list, and otherwise [alone]. */
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    open: SettingsTopic,
    alone: Boolean = false,
    page: @Composable (SettingsTopic) -> Unit,
) {
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }
    val scroll = rememberScrollState()
    if (LocalWindowLayout.current.twoPanes || alone) {
        val pageName = stringResource(open.title)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val list = Panes.of(maxWidth).start
            Row {
                if (!alone) {
                    SettingsList(
                        state = state,
                        actions = actions,
                        open = open,
                        scroll = scroll,
                        onAsk = { dialog = it },
                        modifier = Modifier.width(list).semantics { isTraversalGroup = true },
                    )
                }
                AnimatedContent(
                    targetState = open,
                    transitionSpec = { fadeThrough() },
                    label = "settingsPage",
                    modifier =
                        Modifier.weight(1f).fillMaxHeight().semantics {
                            isTraversalGroup = true
                            paneTitle = pageName
                        },
                ) { page(it) }
            }
        }
    } else {
        SettingsList(state, actions, open = null, scroll, onAsk = { dialog = it })
    }
    dialog?.let { OpenDialog(it, state, actions, onDismiss = { dialog = null }) }
}

@Composable
private fun SettingsList(
    state: SettingsUiState,
    actions: SettingsActions,
    open: SettingsTopic?,
    scroll: ScrollState,
    onAsk: (SettingsDialog) -> Unit,
    modifier: Modifier = Modifier,
) {
    DetailPage(
        title = stringResource(R.string.settings_title),
        onBack = actions.onBack,
        modifier = modifier,
        scroll = scroll,
        titleInBar = true,
    ) {
        Owner(state.app.name, state.recipeCount, onClick = { onAsk(SettingsDialog.Name) })
        YourData(state, open, actions.onOpen)
        Cooking(state, actions, open, onAsk)
        Look(state, actions, onAsk)
        About(state, actions, open)
        Group(title = null) {
            SettingsRow(
                title = stringResource(R.string.settings_delete_all),
                onClick = { onAsk(SettingsDialog.DeleteAll) },
                acts = true,
                titleColor = AromaTheme.colors.error,
            )
        }
        AromaSignature(
            emblemSize = emblemSize(share = 0.52f, max = 240.dp),
            onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
            onClickLabel = stringResource(R.string.settings_source),
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = EndSpace + gestureBar()),
        )
    }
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
        Column(Modifier.scrollsInSheet().padding(bottom = Space.s16)) {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    if (index > 0) Separator()
                    SelectRow(
                        label = stringResource(mode.labelRes()),
                        selected = mode == state.app.themeMode,
                        onSelect = { actions.onChange { it.copy(themeMode = mode) } },
                    )
                }
            }
            if (state.dynamicColorAvailable) {
                Separator()
                SwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    checked = state.app.dynamicColor,
                    onCheckedChange = { on -> actions.onChange { it.copy(dynamicColor = on) } },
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

/** Whose kitchen it is, and how many recipes are in it. A tap changes the name. */
@Composable
private fun Owner(name: String?, recipes: Int, onClick: () -> Unit) {
    val type = AromaTheme.type
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PageMargin)
            .pressScale(interaction)
            .clickable(
                interaction,
                null,
                role = Role.Button,
                onClickLabel = stringResource(R.string.settings_name_title),
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(PortraitSize).surface(CircleShape).indication(interaction, PressTint), contentAlignment = Alignment.Center) {
            val initial = initialOf(name)
            if (initial != null) {
                Text(initial, type.hero, Modifier.clearAndSetSemantics {})
            } else {
                DecorativeIcon(R.drawable.ic_person, AromaTheme.colors.ink, size = PortraitSign)
            }
        }
        Text(
            text = name ?: stringResource(R.string.settings_name_add),
            style = type.feature,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = Space.s16),
        )
        if (name != null && recipes > 0) {
            Text(pluralStringResource(R.plurals.recipe_count, recipes, recipes), type.subtitle, Modifier.padding(top = 2.dp))
        }
    }
}

private val PortraitSize = 96.dp
private val PortraitSign = 38.dp

/** Leads to a page. The one that is [open] beside the list has a ground of its own. */
@Composable
private fun TopicRow(
    topic: SettingsTopic,
    open: SettingsTopic?,
    onOpen: (SettingsTopic) -> Unit,
    status: String? = null,
    statusColor: Color = AromaTheme.colors.inkSecondary,
    value: String? = null,
) {
    val raised = AromaTheme.colors.raised
    val shown by animateFloatAsState(if (topic == open) 1f else 0f, Motion.state(), label = "openTopic")
    SettingsRow(
        title = stringResource(topic.title),
        description = status,
        descriptionColor = statusColor,
        value = value,
        onClick = { onOpen(topic) },
        modifier =
            Modifier.semantics { if (topic == open) selected = true }.drawBehind {
                val side = Space.s8.toPx()
                val room = Size(size.width - side * 2, size.height)
                if (shown > 0f) drawRoundRect(raised, Offset(side, 0f), room, CornerRadius(Radius.field.toPx()), alpha = shown)
            },
    )
}

@Composable
private fun YourData(state: SettingsUiState, open: SettingsTopic?, onOpen: (SettingsTopic) -> Unit) {
    val colors = AromaTheme.colors
    Group(stringResource(R.string.settings_your_data)) {
        TopicRow(
            topic = SettingsTopic.Backup,
            open = open,
            onOpen = onOpen,
            status = backupStatus(state.backup),
            // A backup that is still missing is as dark as the title.
            statusColor =
                when {
                    state.backup.failed -> colors.error
                    state.backup.last == null && state.recipeCount > 0 -> colors.ink
                    else -> colors.inkSecondary
                },
        )
        Separator()
        TopicRow(
            topic = SettingsTopic.Mealie,
            open = open,
            onOpen = onOpen,
            status = syncStatus(state.sync),
            statusColor = if (state.sync.account != null && state.sync.failure != null) colors.error else colors.inkSecondary,
        )
        Separator()
        TopicRow(SettingsTopic.Privacy, open, onOpen, status = stringResource(R.string.settings_privacy_status))
    }
}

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
private fun syncStatus(sync: SyncStatus): String =
    when {
        sync.account == null -> stringResource(R.string.settings_mealie_off)
        sync.running -> stringResource(R.string.settings_mealie_syncing)
        sync.failure == SyncFailure.Refused -> stringResource(R.string.settings_mealie_refused)
        sync.failure != null -> stringResource(R.string.settings_mealie_failed)
        sync.lastSynced != null -> stringResource(R.string.settings_mealie_synced, dateTime(sync.lastSynced))
        else -> stringResource(R.string.settings_mealie_connected)
    }

@Composable
private fun Cooking(state: SettingsUiState, actions: SettingsActions, open: SettingsTopic?, onAsk: (SettingsDialog) -> Unit) {
    Group(stringResource(R.string.settings_kitchen)) {
        SettingsRow(title = stringResource(R.string.settings_cooking), onClick = { onAsk(SettingsDialog.Cooking) })
        Separator()
        TopicRow(SettingsTopic.Organizers, open, actions.onOpen)
        Separator()
        TopicRow(SettingsTopic.Ai, open, actions.onOpen, value = state.ai.summary().asAddress())
        Separator()
        SwitchRow(
            title = stringResource(R.string.settings_offer_shopping),
            checked = state.app.offerShopping,
            onCheckedChange = { on -> actions.onChange { it.copy(offerShopping = on) } },
        )
    }
}

@Composable
private fun Look(state: SettingsUiState, actions: SettingsActions, onAsk: (SettingsDialog) -> Unit) {
    Group(stringResource(R.string.settings_look)) {
        SettingsRow(title = stringResource(R.string.home_customize), onClick = actions.onCustomizeHome)
        Separator()
        SettingsRow(
            title = stringResource(R.string.settings_theme),
            value = stringResource(state.app.themeMode.labelRes()),
            onClick = { onAsk(SettingsDialog.Theme) },
        )
        Separator()
        SettingsRow(
            title = stringResource(R.string.settings_language),
            value = stringResource(state.language.labelRes()),
            onClick = { onAsk(SettingsDialog.Language) },
        )
    }
}

@Composable
private fun About(state: SettingsUiState, actions: SettingsActions, open: SettingsTopic?) {
    Group(stringResource(R.string.settings_about)) {
        Version(state, actions)
        Separator()
        SwitchRow(
            title = stringResource(R.string.settings_updates_at_start),
            checked = state.app.checkUpdatesAtStart,
            onCheckedChange = { on -> actions.onChange { it.copy(checkUpdatesAtStart = on) } },
        )
        Separator()
        SettingsRow(
            title = stringResource(R.string.settings_source),
            value = stringResource(R.string.settings_source_place),
            onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
            trailing = {
                DecorativeIcon(
                    R.drawable.ic_arrow_up_right,
                    AromaTheme.colors.inkSecondary,
                    Modifier.onEndMargin(R.drawable.ic_arrow_up_right),
                )
            },
        )
        Separator()
        TopicRow(SettingsTopic.Licenses, open, actions.onOpen)
    }
}

/** Below the version stands the search for a newer one, until there is one to install. */
@Composable
private fun ColumnScope.Version(state: SettingsUiState, actions: SettingsActions) {
    val update = state.update
    val found =
        when (update) {
            is UpdateState.Available -> stringResource(R.string.settings_updates_available, update.version)
            is UpdateState.Downloading -> stringResource(R.string.settings_updates_downloading, update.update.version, update.percent)
            UpdateState.Unknown, UpdateState.Checking, UpdateState.Current, UpdateState.Failed -> null
        }
    SettingsRow(
        title = stringResource(R.string.settings_version, state.version),
        description = found,
        modifier = Modifier.announcesChanges(),
        trailing =
            if (update is UpdateState.Available) {
                {
                    SecondaryButton(
                        stringResource(R.string.settings_updates_install),
                        onClick = { actions.onInstallUpdate(update) },
                        compact = true,
                    )
                }
            } else {
                null
            },
    )
    if (found == null) {
        Separator()
        SettingsRow(
            title = stringResource(R.string.settings_updates_check),
            description =
                when (update) {
                    UpdateState.Checking -> stringResource(R.string.settings_updates_checking)
                    UpdateState.Current -> stringResource(R.string.settings_updates_current)
                    UpdateState.Failed -> stringResource(R.string.settings_updates_failed)
                    else -> null
                },
            onClick = actions.onCheckForUpdates.takeIf { update != UpdateState.Checking },
            acts = true,
            modifier = Modifier.announcesChanges(),
        )
    }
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
