package app.aroma.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import app.aroma.R
import app.aroma.feature.editor.AddRecipeActions
import app.aroma.feature.editor.AddRecipeScreen
import app.aroma.feature.editor.AddRecipeViewModel
import app.aroma.feature.editor.EditorActions
import app.aroma.feature.editor.EditorScreen
import app.aroma.feature.editor.EditorViewModel
import app.aroma.feature.editor.ImportOutcome
import app.aroma.feature.editor.WatchClipboard
import app.aroma.feature.editor.copiedText
import app.aroma.ui.aromaViewModel
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
internal fun AddRecipeDestination(route: AddRecipeRoute, nav: NavController, snackbar: SnackbarHostState, requests: PageRequests) {
    val shared = remember { requests.shared }
    val vm = aromaViewModel { AddRecipeViewModel(imports, settings, aiSettings, it, route.sharedUrl, shared, route.job) }
    LaunchedEffect(vm) { requests.shared = null }
    val state by vm.state.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    WatchClipboard(vm::onClipboardChange)
    // Back after a share leads to the app it came from, while the arrow at the top stays in Aroma.
    val activity = LocalActivity.current
    val fromShare = rememberSaveable { route.sharedUrl != null || shared != null }
    BackHandler(enabled = fromShare && activity?.isTaskRoot == false) { activity?.finish() }
    val messages = rememberMessages(snackbar)
    EventEffect(vm.failures, messages::show)
    val outcome = state.import?.outcome
    LaunchedEffect(outcome) {
        if (outcome != null) vm.onOutcomeShown()
        if (outcome is ImportOutcome.Added) nav.replaceAddPage(RecipeRoute(outcome.recipeId))
    }
    // A notification says when an import that was left alone is done. Most are done while the cook watches, so Aroma asks
    // for the permission only once one takes longer.
    val askForNotifications = rememberNotificationPermissionRequest()
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.isImporting) {
        if (state.isImporting && !askedForNotifications) {
            delay(LONG_IMPORT_MILLIS)
            askedForNotifications = askForNotifications()
        }
    }
    AddRecipeScreen(
        state = state,
        actions =
            AddRecipeActions(
                onBack = { nav.popBackStack() },
                onInputChange = vm::onInputChange,
                onPaste = { scope.launch { clipboard.copiedText(context)?.let(vm::paste) } },
                onImportCopied = {
                    scope.launch {
                        clipboard.copiedText(context)?.let(vm::paste)
                        vm.import()
                    }
                },
                onOpenApp = messages::opening,
                onAddPhotos = vm::addPhotos,
                onRemovePhoto = vm::removePhoto,
                onUseAiChange = vm::setUseAi,
                onTranslateChange = vm::setTranslate,
                onImport = vm::import,
                onImportWithAi = {
                    vm.setUseAi(true)
                    vm.import()
                },
                onOpenPage = context::openWebPage,
                onCancelImport = vm::cancelImport,
                onAiDisclosed = vm::onAiDisclosed,
                onAiDeclined = vm::onAiDeclined,
                onSetUpAi = { nav.navigate(AiSettingsRoute) },
                onWrite = { name -> nav.replaceAddPage(EditorRoute(UUID.randomUUID().toString(), newName = name)) },
            ),
    )
}

private const val LONG_IMPORT_MILLIS = 4_000L

@Composable
internal fun EditorDestination(route: EditorRoute, nav: NavController, snackbar: SnackbarHostState) {
    val locale = currentLocale()
    val newName = route.newName.ifEmpty { null }
    val vm = aromaViewModel { EditorViewModel(route.id, newName, recipes, organizers, photos, documents, locale, it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val messages = rememberMessages(snackbar)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::setPhoto) }
    EventEffect(vm.events) {
        if (nav.popBackStack<EditorRoute>(inclusive = true) && newName != null) nav.navigate(RecipeRoute(route.id))
    }
    var leaving by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = state.isChanged) { leaving = true }
    EditorScreen(
        state = state,
        actions =
            EditorActions(
                onBack = { if (state.isChanged) leaving = true else nav.popBackStack() },
                onSave = vm::save,
                onChange = vm::update,
                onPickImage = {
                    messages.opening { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                },
                onRetry = vm::load,
            ),
    )
    if (leaving) {
        AromaAlertDialog(
            onDismiss = { leaving = false },
            title = stringResource(R.string.editor_leave_title),
            text = stringResource(R.string.editor_leave_message),
            confirmLabel = stringResource(R.string.editor_leave),
            onConfirm = {
                leaving = false
                nav.popBackStack()
            },
            dismissLabel = stringResource(R.string.editor_stay),
            destructive = true,
        )
    }
}
