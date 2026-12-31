package app.aroma.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.data.backup.BACKUP_TYPE
import app.aroma.data.backup.backupName
import app.aroma.feature.settings.AiSettingsActions
import app.aroma.feature.settings.AiSettingsScreen
import app.aroma.feature.settings.AiSettingsViewModel
import app.aroma.feature.settings.BackupActions
import app.aroma.feature.settings.BackupEvent
import app.aroma.feature.settings.BackupScreen
import app.aroma.feature.settings.BackupViewModel
import app.aroma.feature.settings.LicensesScreen
import app.aroma.feature.settings.MealieActions
import app.aroma.feature.settings.MealieScreen
import app.aroma.feature.settings.MealieViewModel
import app.aroma.feature.settings.OrganizersActions
import app.aroma.feature.settings.OrganizersScreen
import app.aroma.feature.settings.OrganizersViewModel
import app.aroma.feature.settings.PrivacyActions
import app.aroma.feature.settings.PrivacyScreen
import app.aroma.feature.settings.SettingsActions
import app.aroma.feature.settings.SettingsScreen
import app.aroma.feature.settings.SettingsTopic
import app.aroma.feature.settings.SettingsViewModel
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.messageRes
import app.aroma.ui.theme.LocalWindowLayout
import java.time.LocalDate

private fun AppContainer.settingsViewModel() =
    SettingsViewModel(settings, updates, aiSettings, backupLog, sync, recipes, ::deleteAllData, appSettings.value)

@Composable
internal fun SettingsDestination(nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val vm = aromaViewModel { settingsViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    val twoPanes = LocalWindowLayout.current.twoPanes
    var beside by rememberSaveable { mutableStateOf<SettingsTopic?>(null) }
    // When the window gets narrower, the page chosen beside the list stays, with all that is typed there. Only the list goes.
    val alone = beside != null && !twoPanes
    val close = { beside = null }
    BackHandler(enabled = alone, close)
    SettingsScreen(
        state = state,
        actions =
            SettingsActions(
                onBack = { nav.popBackStack() },
                onOpen = { if (twoPanes) beside = it else nav.navigate(it.route) },
                onChange = vm::changeSettings,
                onCustomizeHome = {
                    requests.home.start()
                    nav.popBackStack()
                },
                onLanguageChange = vm::setLanguage,
                onCheckForUpdates = vm::checkForUpdates,
                onInstallUpdate = vm::installUpdate,
                onOpenUrl = LocalContext.current::openWebPage,
                onDeleteAll = vm::deleteAllData,
            ),
        open = beside ?: SettingsTopic.entries.first(),
        alone = alone,
    ) { topic -> PageBeside(topic, nav, snackbar, onBack = close.takeIf { alone }, onOpen = { beside = it }) }
}

/** While the list stays in view, a page needs no way back. */
@Composable
private fun PageBeside(
    topic: SettingsTopic,
    nav: NavController,
    snackbar: SnackbarHostState,
    onBack: (() -> Unit)?,
    onOpen: (SettingsTopic) -> Unit,
) = when (topic) {
    SettingsTopic.Backup -> BackupDestination(nav, snackbar, onBack, onStart = { onOpen(topic) })
    SettingsTopic.Mealie -> MealieDestination(nav, snackbar, onBack)
    SettingsTopic.Privacy -> PrivacyDestination(nav, snackbar, onBack, onOpen)
    SettingsTopic.Organizers -> OrganizersDestination(nav, snackbar, onBack)
    SettingsTopic.Ai -> AiSettingsDestination(nav, snackbar, onBack)
    SettingsTopic.Licenses -> LicensesScreen(onBack)
}

private val SettingsTopic.route: Any
    get() =
        when (this) {
            SettingsTopic.Backup -> BackupRoute
            SettingsTopic.Mealie -> MealieRoute
            SettingsTopic.Privacy -> PrivacyRoute
            SettingsTopic.Organizers -> OrganizersRoute
            SettingsTopic.Ai -> AiSettingsRoute
            SettingsTopic.Licenses -> LicensesRoute
        }

@Composable
internal fun OrganizersDestination(nav: NavController, snackbar: SnackbarHostState, onBack: (() -> Unit)? = { nav.popBackStack() }) {
    val vm = aromaViewModel { OrganizersViewModel(organizers) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    OrganizersScreen(
        state = state,
        actions =
            OrganizersActions(
                onBack = onBack,
                onCreate = vm::create,
                onRename = vm::rename,
                onDelete = vm::delete,
            ),
    )
}

@Composable
internal fun AiSettingsDestination(nav: NavController, snackbar: SnackbarHostState, onBack: (() -> Unit)? = { nav.popBackStack() }) {
    val vm = aromaViewModel { AiSettingsViewModel(aiSettings, ai, serverImports) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    AiSettingsScreen(
        state = state,
        actions =
            AiSettingsActions(
                onBack = onBack,
                onOnChange = vm::setOn,
                onChoose = vm::choose,
                onAddressChange = vm::setAddress,
                onKeyChange = vm::setKey,
                onModelChange = vm::setModel,
                onLoadModels = vm::loadModels,
                onTest = vm::testConnection,
            ),
    )
}

@Composable
internal fun MealieDestination(nav: NavController, snackbar: SnackbarHostState, onBack: (() -> Unit)? = { nav.popBackStack() }) {
    val vm = aromaViewModel { MealieViewModel(sync, serverImports, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    MealieScreen(
        state = state,
        actions =
            MealieActions(
                onBack = onBack,
                onAddressChange = vm::setAddress,
                onFind = vm::find,
                onChangeServer = vm::changeServer,
                onUsernameChange = vm::setUsername,
                onToggleToken = vm::toggleToken,
                onConnect = vm::connect,
                onSyncNow = vm::syncNow,
                onStop = vm::stop,
                onPhotosOfflineChange = vm::setPhotosOffline,
                onReadLinksChange = vm::setReadLinks,
                onDisconnect = vm::disconnect,
            ),
    )
}

/** This page stands beside the list even if nobody has chosen it. Once something is done on it, [onStart] chooses it. */
@Composable
internal fun BackupDestination(
    nav: NavController,
    snackbar: SnackbarHostState,
    onBack: (() -> Unit)? = { nav.popBackStack() },
    onStart: () -> Unit = {},
) {
    val vm = aromaViewModel { BackupViewModel(backups, autoBackups, backupLog, documents) }
    val state by vm.state.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val messages = rememberMessages(snackbar)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri -> uri?.let(vm::export) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::pick) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::setFolder) }
    EventEffect(vm.failures) { messages.show(it.messageRes()) }
    EventEffect(vm.events) { event ->
        when (event) {
            is BackupEvent.Exported -> {
                messages.show(resources.getQuantityString(R.plurals.backup_exported, event.recipes, event.recipes))
            }

            BackupEvent.Restored -> {
                messages.show(R.string.backup_restored)
            }
        }
    }
    BackupScreen(
        state = state,
        actions =
            BackupActions(
                onBack = onBack,
                onExport = {
                    onStart()
                    messages.opening { save.launch(backupName(LocalDate.now())) }
                },
                onPickBackup = {
                    onStart()
                    messages.opening { open.launch(TypesListedForZip) }
                },
                onRestore = vm::restore,
                onDismissPreview = vm::dismissPreview,
                onPickFolder = {
                    onStart()
                    messages.opening { folder.launch(null) }
                },
                onIntervalChange = vm::setInterval,
            ),
    )
}

private val TypesListedForZip = arrayOf(BACKUP_TYPE, "application/x-zip-compressed", "application/octet-stream")

@Composable
internal fun PrivacyDestination(
    nav: NavController,
    snackbar: SnackbarHostState,
    onBack: (() -> Unit)? = { nav.popBackStack() },
    onOpen: (SettingsTopic) -> Unit = { nav.navigate(it.route) },
) {
    val vm = aromaViewModel { settingsViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    PrivacyScreen(
        state = state,
        actions =
            PrivacyActions(
                onBack = onBack,
                onOpen = onOpen,
                onCheckUpdatesAtStartChange = { check -> vm.changeSettings { it.copy(checkUpdatesAtStart = check) } },
            ),
    )
}
