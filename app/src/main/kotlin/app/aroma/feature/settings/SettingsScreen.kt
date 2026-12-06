package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.ai.AiSetup
import app.aroma.data.backup.AutoBackupState
import app.aroma.data.settings.AppLanguage
import app.aroma.data.settings.HomeSection
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.data.settings.ThemeMode
import app.aroma.data.sync.SyncStatus
import app.aroma.data.update.UpdateState
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaSignature
import app.aroma.ui.components.ChoiceRow
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.IconCircle
import app.aroma.ui.components.IconCircleMark
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.Monogram
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.emblemSize
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import java.time.Instant

data class SettingsUiState(
    val name: String? = null,
    val recipeCount: Int = 0,
    val themeMode: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val dynamicColorAvailable: Boolean = false,
    val homeSections: Set<HomeSection> = HomeSection.SHOWN_BY_DEFAULT,
    val language: AppLanguage = AppLanguage.System,
    val keepScreenOn: Boolean = true,
    val showNextStep: Boolean = true,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val amountsInSteps: Boolean = false,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val offerShopping: Boolean = true,
    val version: String = "",
    val update: UpdateState = UpdateState.Unknown,
    val checkUpdatesAtStart: Boolean = false,
    val ai: AiSettingsState = AiSettingsState(AiSetup(), on = false, hasKey = false, disclosed = false),
    val backup: AutoBackupState = AutoBackupState(),
    val sync: SyncStatus = SyncStatus(),
)

data class SettingsActions(
    val onBack: () -> Unit = {},
    val onNameChange: (String) -> Unit = {},
    val onThemeModeChange: (ThemeMode) -> Unit = {},
    val onDynamicColorChange: (Boolean) -> Unit = {},
    val onHomeSectionChange: (HomeSection, Boolean) -> Unit = { _, _ -> },
    val onLanguageChange: (AppLanguage) -> Unit = {},
    val onKeepScreenOnChange: (Boolean) -> Unit = {},
    val onShowNextStepChange: (Boolean) -> Unit = {},
    val onIngredientsInStepsChange: (IngredientsInSteps) -> Unit = {},
    val onAmountsInStepsChange: (Boolean) -> Unit = {},
    val onMeasuresChange: (MeasureSystem) -> Unit = {},
    val onOfferShoppingChange: (Boolean) -> Unit = {},
    val onOpenOrganizers: () -> Unit = {},
    val onOpenAi: () -> Unit = {},
    val onOpenBackup: () -> Unit = {},
    val onOpenMealie: () -> Unit = {},
    val onOpenPrivacy: () -> Unit = {},
    val onCheckForUpdates: () -> Unit = {},
    val onInstallUpdate: (UpdateState.Available) -> Unit = {},
    val onCheckUpdatesAtStartChange: (Boolean) -> Unit = {},
    val onOpenLicenses: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onDeleteAll: () -> Unit = {},
)

private const val AROMA_REPOSITORY = "https://github.com/hazymorning/Aroma"

private enum class SettingsSheet { Theme, HomeSections, Language, Cooking }

/** Groups run in order of importance; deleting all data stands apart at the end. */
@Composable
fun SettingsScreen(state: SettingsUiState, actions: SettingsActions, modifier: Modifier = Modifier) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<SettingsSheet?>(null) }
    DetailPage(title = stringResource(R.string.settings_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            Profile(state.name, state.recipeCount, onClick = { naming = true })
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
                    warning = state.sync.account != null && state.sync.failure != null,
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
            Group(stringResource(R.string.settings_recipes)) {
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
                    onClick = { sheet = SettingsSheet.Cooking },
                )
                Separator(start = SettingsTextEdge)
                SettingsRow(
                    title = stringResource(R.string.settings_organizers),
                    icon = R.drawable.ic_tag,
                    onClick = actions.onOpenOrganizers,
                )
                Separator(start = SettingsTextEdge)
                SwitchRow(
                    title = stringResource(R.string.settings_offer_shopping),
                    icon = R.drawable.ic_basket_add,
                    checked = state.offerShopping,
                    onCheckedChange = actions.onOfferShoppingChange,
                )
            }
            Group(stringResource(R.string.settings_look)) {
                SettingsRow(
                    title = stringResource(R.string.settings_theme),
                    icon = R.drawable.ic_contrast,
                    value = stringResource(state.themeMode.labelRes()),
                    onClick = { sheet = SettingsSheet.Theme },
                )
                Separator(start = SettingsTextEdge)
                SettingsRow(
                    title = stringResource(R.string.settings_home),
                    icon = R.drawable.ic_home,
                    value = pluralStringResource(R.plurals.settings_home_sections, state.homeSections.size, state.homeSections.size),
                    onClick = { sheet = SettingsSheet.HomeSections },
                )
                Separator(start = SettingsTextEdge)
                SettingsRow(
                    title = stringResource(R.string.settings_language),
                    icon = R.drawable.ic_globe,
                    value = stringResource(state.language.labelRes()),
                    onClick = { sheet = SettingsSheet.Language },
                )
            }
            Group(stringResource(R.string.settings_about)) {
                UpdateRow(state.version, state.update, actions.onCheckForUpdates, actions.onInstallUpdate)
                Separator(start = SettingsTextEdge)
                SwitchRow(
                    title = stringResource(R.string.settings_updates_at_start),
                    icon = R.drawable.ic_update,
                    checked = state.checkUpdatesAtStart,
                    onCheckedChange = actions.onCheckUpdatesAtStartChange,
                )
                Separator(start = SettingsTextEdge)
                SettingsRow(
                    title = stringResource(R.string.settings_source),
                    icon = R.drawable.ic_code,
                    value = stringResource(R.string.settings_source_place),
                    onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
                    chevron = false,
                    trailing = { OutsideMark() },
                )
                Separator(start = SettingsTextEdge)
                SettingsRow(
                    title = stringResource(R.string.settings_licenses),
                    icon = R.drawable.ic_document,
                    onClick = actions.onOpenLicenses,
                )
            }
            TonalBox(contentPadding = PaddingValues(), modifier = Modifier.padding(top = SectionGap)) {
                SettingsRow(
                    title = stringResource(R.string.settings_delete_all),
                    icon = R.drawable.ic_delete,
                    onClick = { confirmDelete = true },
                    chevron = false,
                )
            }
            AromaSignature(
                emblemSize = emblemSize(EMBLEM_SHARE, EmblemMax),
                onClick = { actions.onOpenUrl(AROMA_REPOSITORY) },
                onClickLabel = stringResource(R.string.settings_source),
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = EndSpace + gestureBar()),
            )
        }
    }
    when (sheet) {
        SettingsSheet.Theme -> {
            ThemeSheet(state, actions) { sheet = null }
        }

        SettingsSheet.HomeSections -> {
            HomeSectionsSheet(state.homeSections, actions.onHomeSectionChange) { sheet = null }
        }

        SettingsSheet.Language -> {
            ChoiceSheet(
                title = stringResource(R.string.settings_language),
                options = AppLanguage.entries,
                selected = state.language,
                optionLabel = { stringResource(it.labelRes()) },
                onSelect = actions.onLanguageChange,
                onDismiss = { sheet = null },
            )
        }

        SettingsSheet.Cooking -> {
            CookingSheet(state, actions, onDismiss = { sheet = null })
        }

        null -> {}
    }
    if (naming) {
        NameDialog(
            name = state.name.orEmpty(),
            onConfirm = {
                naming = false
                actions.onNameChange(it)
            },
            onDismiss = { naming = false },
        )
    }
    if (confirmDelete) {
        AromaAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.settings_delete_all_title),
            text = stringResource(R.string.settings_delete_all_message),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                actions.onDeleteAll()
            },
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
        )
    }
}

@Composable
private fun Profile(name: String?, recipes: Int, onClick: () -> Unit) {
    val colors = AromaTheme.colors
    TonalBox(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Monogram(name, ProfileMonogram, style = AromaTheme.type.monogramLarge)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = Space.s16),
            ) {
                Text(
                    text = name ?: stringResource(R.string.settings_name_add),
                    // The invitation reads in full at any size, breaking between its words; a name keeps to its line.
                    style = if (name == null) AromaTheme.type.section.copy(hyphens = Hyphens.None) else AromaTheme.type.section,
                    color = if (name == null) colors.accent else colors.ink,
                    maxLines = if (name == null) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // What a name is for until there is one, then how many recipes there are, but never none.
                val about =
                    when {
                        name == null -> stringResource(R.string.settings_name_reason)
                        recipes > 0 -> pluralStringResource(R.plurals.settings_recipes_here, recipes, recipes)
                        else -> null
                    }
                if (about != null) Text(text = about, style = AromaTheme.type.meta, modifier = Modifier.padding(top = Space.s4))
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

/** Name for Home's greeting; saving an empty one clears it. */
@Composable
private fun NameDialog(name: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    AromaAlertDialog(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.settings_name_title),
        confirmLabel = stringResource(R.string.action_save),
        onConfirm = { onConfirm(text) },
        dismissLabel = stringResource(R.string.action_cancel),
        content = {
            LabeledTextField(
                value = text,
                onValueChange = { text = it },
                label = null,
                placeholder = stringResource(R.string.settings_name_placeholder),
                supportingText = stringResource(R.string.settings_name_hint),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onConfirm(text) }),
            )
        },
    )
}

/** Status of a data safeguard such as backup or sync, in red when it needs attention. */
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
            .heightIn(min = StatusRowHeight)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = BoxPadding, vertical = Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconCircleMark(icon)
        Column(
            Modifier
                .weight(1f)
                .padding(start = StatusGap),
        ) {
            Text(title, style = AromaTheme.type.body)
            Text(
                status,
                style = AromaTheme.type.meta,
                color = if (warning) colors.error else colors.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = colors.inkSecondary,
            modifier = Modifier.size(Glyph.control),
        )
    }
}

@Composable
private fun backupStatus(backup: AutoBackupState): String =
    when {
        backup.failed -> stringResource(R.string.settings_backup_failed)
        backup.lastBackup != null -> stringResource(R.string.settings_backup_last, dateTime(backup.lastBackup))
        else -> stringResource(R.string.settings_backup_none)
    }

@Composable
private fun syncStatus(sync: SyncStatus): String =
    when {
        sync.account == null -> stringResource(R.string.settings_mealie_off)
        sync.running -> stringResource(R.string.settings_mealie_syncing)
        sync.failure != null -> stringResource(R.string.settings_mealie_failed)
        sync.lastSynced != null -> stringResource(R.string.settings_mealie_synced, dateTime(sync.lastSynced))
        else -> stringResource(R.string.settings_mealie_connected)
    }

@Composable
private fun dateTime(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

/** Marks a row that opens a page in the browser. */
@Composable
private fun OutsideMark() {
    Icon(
        painterResource(R.drawable.ic_arrow_up_right),
        contentDescription = null,
        tint = AromaTheme.colors.inkSecondary,
        modifier = Modifier.size(Glyph.control),
    )
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemeSheet(state: SettingsUiState, actions: SettingsActions, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.settings_theme), sheetState = rememberFullSheetState()) {
        Column(Modifier.padding(bottom = Space.s16)) {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { mode ->
                    ChoiceRow(
                        label = stringResource(mode.labelRes()),
                        chosen = mode == state.themeMode,
                        modifier =
                            Modifier.selectable(
                                selected = mode == state.themeMode,
                                role = Role.RadioButton,
                            ) { actions.onThemeModeChange(mode) },
                    )
                }
            }
            if (state.dynamicColorAvailable) {
                Separator(Modifier.padding(vertical = Space.s8))
                SwitchRow(
                    title = stringResource(R.string.settings_dynamic_color),
                    checked = state.dynamicColor,
                    onCheckedChange = actions.onDynamicColorChange,
                    onSheet = true,
                )
            }
        }
    }
}

/** Stays open while toggling so several sections can be changed at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeSectionsSheet(shown: Set<HomeSection>, onToggle: (HomeSection, Boolean) -> Unit, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.settings_home), sheetState = rememberFullSheetState()) {
        Column(Modifier.padding(bottom = Space.s16)) {
            HomeSection.entries.forEach { section ->
                val on = section in shown
                ChoiceRow(
                    label = stringResource(section.labelRes()),
                    chosen = on,
                    modifier = Modifier.toggleable(value = on, role = Role.Checkbox) { onToggle(section, it) },
                )
            }
        }
    }
}

private fun HomeSection.labelRes(): Int =
    when (this) {
        HomeSection.Today -> R.string.home_today
        HomeSection.Week -> R.string.home_this_week
        HomeSection.Shopping -> R.string.home_shopping_list
        HomeSection.Pantry -> R.string.pantry_title
        HomeSection.Ideas -> R.string.home_ideas
        HomeSection.Quick -> R.string.home_quick
        HomeSection.Newest -> R.string.home_newest
    }

/** Tapping checks for updates; a found update gets a button that downloads and installs it. */
@Composable
private fun UpdateRow(version: String, update: UpdateState, onCheck: () -> Unit, onInstall: (UpdateState.Available) -> Unit) {
    val status =
        when (update) {
            UpdateState.Unknown -> {
                null
            }

            UpdateState.Checking -> {
                stringResource(R.string.settings_updates_checking)
            }

            UpdateState.Current -> {
                stringResource(R.string.settings_updates_current)
            }

            UpdateState.Failed -> {
                stringResource(R.string.settings_updates_failed)
            }

            is UpdateState.Available -> {
                stringResource(R.string.settings_updates_available, update.version)
            }

            is UpdateState.Downloading -> {
                val percent = (update.progress * 100).toInt()
                stringResource(R.string.settings_updates_downloading, update.update.version, percent)
            }
        }
    val canCheck = update == UpdateState.Unknown || update == UpdateState.Current || update == UpdateState.Failed
    SettingsRow(
        title = stringResource(R.string.settings_version),
        icon = R.drawable.ic_info,
        value = version.takeIf { update !is UpdateState.Available },
        description = status,
        onClick = onCheck.takeIf { canCheck },
        chevron = false,
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        trailing =
            (update as? UpdateState.Available)?.let { available ->
                { SecondaryButton(stringResource(R.string.settings_updates_install), onClick = { onInstall(available) }, compact = true) }
            },
    )
}

private fun ThemeMode.labelRes() =
    when (this) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    }

private fun AppLanguage.labelRes() =
    when (this) {
        AppLanguage.System -> R.string.settings_language_system
        AppLanguage.German -> R.string.settings_language_german
        AppLanguage.English -> R.string.settings_language_english
    }

/** Larger than Home's monogram. */
private val ProfileMonogram = 56.dp

/** Fits two lines of text beside the icon circle. */
private val StatusRowHeight = 72.dp
private val StatusGap = Space.s16
private val StatusTextEdge = BoxPadding + IconCircle + StatusGap

/**
 * Height of the gesture bar, or 0 with navigation buttons. The page ends [EndSpace] above the system bar. A gesture
 * bar is see-through, so it adds to the space under the signature, and the same is added above it. A button bar is
 * visible and is itself the end of the page.
 */
@Composable
private fun gestureBar(): Dp {
    val density = LocalDensity.current
    val bar = WindowInsets.navigationBars.getBottom(density) - WindowInsets.tappableElement.getBottom(density)
    return with(density) { bar.coerceAtLeast(0).toDp() }
}

/** The emblem takes this share of the screen's width, up to the size it was drawn at. */
private const val EMBLEM_SHARE = 0.4f
private val EmblemMax = 300.dp
