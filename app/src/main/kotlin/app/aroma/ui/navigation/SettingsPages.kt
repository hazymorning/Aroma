package app.aroma.ui.navigation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import app.aroma.feature.settings.SettingsViewModel
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.messageRes
import java.time.LocalDate

private fun AppContainer.settingsViewModel() = SettingsViewModel(settings, updates, aiSettings, backupLog, sync, recipes, ::deleteAllData)

@Composable
internal fun SettingsDestination(nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val vm = aromaViewModel { settingsViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    SettingsScreen(
        state = state,
        actions =
            SettingsActions(
                onBack = { nav.popBackStack() },
                onChange = vm::changeSettings,
                onCustomizeHome = {
                    requests.home.start()
                    nav.popBackStack()
                },
                onLanguageChange = vm::setLanguage,
                onOpenOrganizers = { nav.navigate(OrganizersRoute) },
                onOpenAi = { nav.navigate(AiSettingsRoute) },
                onOpenBackup = { nav.navigate(BackupRoute) },
                onOpenMealie = { nav.navigate(MealieRoute) },
                onOpenPrivacy = { nav.navigate(PrivacyRoute) },
                onCheckForUpdates = vm::checkForUpdates,
                onInstallUpdate = vm::installUpdate,
                onOpenLicenses = { nav.navigate(LicensesRoute) },
                onOpenUrl = LocalContext.current::openWebPage,
                onDeleteAll = vm::deleteAllData,
            ),
    )
}

@Composable
internal fun OrganizersDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { OrganizersViewModel(organizers) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    OrganizersScreen(
        state = state,
        actions =
            OrganizersActions(
                onBack = { nav.popBackStack() },
                onCreate = vm::create,
                onRename = vm::rename,
                onDelete = vm::delete,
            ),
    )
}

@Composable
internal fun AiSettingsDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { AiSettingsViewModel(aiSettings, ai, serverImports) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    AiSettingsScreen(
        state = state,
        actions =
            AiSettingsActions(
                onBack = { nav.popBackStack() },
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
internal fun MealieDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { MealieViewModel(sync, serverImports, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    MealieScreen(
        state = state,
        actions =
            MealieActions(
                onBack = { nav.popBackStack() },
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

@Composable
internal fun BackupDestination(nav: NavController, snackbar: SnackbarHostState) {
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
                onBack = { nav.popBackStack() },
                onExport = { messages.opening { save.launch(backupName(LocalDate.now())) } },
                onPickBackup = { messages.opening { open.launch(TypesListedForZip) } },
                onRestore = vm::restore,
                onDismissPreview = vm::dismissPreview,
                onPickFolder = { messages.opening { folder.launch(null) } },
                onIntervalChange = vm::setInterval,
            ),
    )
}

private val TypesListedForZip = arrayOf(BACKUP_TYPE, "application/x-zip-compressed", "application/octet-stream")

@Composable
internal fun PrivacyDestination(nav: NavController, snackbar: SnackbarHostState) {
    val vm = aromaViewModel { settingsViewModel() }
    val state by vm.state.collectAsStateWithLifecycle()
    EventEffect(vm.failures, rememberMessages(snackbar)::show)
    PrivacyScreen(
        state = state,
        actions =
            PrivacyActions(
                onBack = { nav.popBackStack() },
                onOpenAi = { nav.navigate(AiSettingsRoute) },
                onOpenMealie = { nav.navigate(MealieRoute) },
                onOpenBackup = { nav.navigate(BackupRoute) },
                onCheckUpdatesAtStartChange = { check -> vm.changeSettings { it.copy(checkUpdatesAtStart = check) } },
            ),
    )
}
