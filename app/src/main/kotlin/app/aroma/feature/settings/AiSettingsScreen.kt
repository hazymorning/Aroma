package app.aroma.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.aroma.R
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettingsState
import app.aroma.data.sync.ServerReading
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoiceRow
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetAction
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

data class AiSettingsActions(
    val onBack: () -> Unit = {},
    val onOnChange: (Boolean) -> Unit = {},
    val onChoose: (AiChoice) -> Unit = {},
    val onAddressChange: (String) -> Boolean = { true },
    val onKeyChange: (String) -> Unit = {},
    val onRemoveKey: () -> Unit = {},
    val onModelChange: (String) -> Unit = {},
    val onLoadModels: () -> Unit = {},
    val onTest: () -> Unit = {},
)

/** A sheet the AI's settings open: the service, its address, the key or the model. */
private enum class AiSheet { Service, Address, Key, Model }

/**
 * The AI Aroma reads with, with the user's own key: whether it is used, the service, the address of
 * one of the user's own, the key, the model and a test of all of them together; or the AI of the
 * user's Mealie, with whether Mealie has one set up. At the end, what goes to the service, and what
 * never does.
 */
@Composable
fun AiSettingsScreen(state: AiSettingsUiState, actions: AiSettingsActions, modifier: Modifier = Modifier) {
    var sheet by rememberSaveable { mutableStateOf<AiSheet?>(null) }
    val ai = state.ai
    val setup = ai.setup
    DetailPage(title = stringResource(R.string.ai_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            TonalBox(Modifier.padding(top = HeaderGap), contentPadding = PaddingValues()) {
                SwitchRow(
                    title = stringResource(R.string.ai_use),
                    description = stringResource(R.string.ai_use_hint),
                    checked = ai.on,
                    onCheckedChange = actions.onOnChange,
                )
            }
            Group(stringResource(R.string.ai_connection)) {
                SettingsRow(
                    title = stringResource(R.string.ai_service),
                    value = state.choice.label(),
                    onClick = { sheet = AiSheet.Service },
                )
                if (setup.provider == AiProvider.Mealie) {
                    Separator()
                    SettingsRow(
                        title = stringResource(R.string.ai_mealie),
                        description = mealieResult(state),
                        onClick = actions.onTest.takeIf { state.test != ConnectionTest.Running && ai.server.address != null },
                        chevron = false,
                        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    )
                } else {
                    OwnService(state, actions) { sheet = it }
                }
            }
            Text(
                text = stringResource(if (setup.provider == AiProvider.Mealie) R.string.ai_privacy_mealie else R.string.ai_privacy),
                style = AromaTheme.type.bodySmall,
                color = AromaTheme.colors.inkSecondary,
                modifier = Modifier.padding(top = Space.s12, start = Space.s4, end = Space.s4),
            )
            Spacer(Modifier.navigationBarsPadding().height(SectionGap))
        }
    }
    when (sheet) {
        AiSheet.Service -> {
            ChoiceSheet(
                title = stringResource(R.string.ai_service),
                options = state.choices,
                selected = state.choice,
                optionLabel = { it.label() },
                onSelect = { choice ->
                    actions.onChoose(choice)
                    // A service of the user's own needs its address before anything else.
                    if (choice == AiChoice.OtherAddress) sheet = AiSheet.Address
                },
                onDismiss = { if (sheet == AiSheet.Service) sheet = null },
            )
        }

        AiSheet.Address -> {
            AddressSheet(setup.address, actions.onAddressChange) { sheet = null }
        }

        AiSheet.Key -> {
            KeySheet(ai, actions.onKeyChange, actions.onRemoveKey) { sheet = null }
        }

        AiSheet.Model -> {
            ModelSheet(setup.model, state.models, actions.onModelChange) { sheet = null }
        }

        null -> {}
    }
}

/** The rows of a service the user's key is for: the address of one of the user's own, the key, the model and the test. */
@Composable
private fun ColumnScope.OwnService(state: AiSettingsUiState, actions: AiSettingsActions, open: (AiSheet) -> Unit) {
    val ai = state.ai
    val setup = ai.setup
    if (setup.provider == AiProvider.OpenAiCompatible) {
        Separator()
        SettingsRow(
            title = stringResource(R.string.ai_address),
            value = setup.address.ifBlank { stringResource(R.string.ai_address_missing) },
            description = stringResource(R.string.ai_address_in_clear).takeIf { setup.sendsKeyInTheClear },
            onClick = { open(AiSheet.Address) },
        )
    }
    Separator()
    SettingsRow(
        title = stringResource(R.string.ai_key),
        value = stringResource(ai.keyStatus()),
        onClick = { open(AiSheet.Key) },
    )
    Separator()
    SettingsRow(
        title = stringResource(R.string.ai_model),
        value = setup.model.ifBlank { stringResource(R.string.ai_model_choose) },
        onClick = {
            actions.onLoadModels()
            open(AiSheet.Model)
        },
    )
    Separator()
    SettingsRow(
        title = stringResource(R.string.ai_test),
        description = testResult(state),
        onClick = actions.onTest.takeIf { state.test != ConnectionTest.Running },
        chevron = false,
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    )
}

/** A group of the AI's settings: its head, then the box that holds its rows. */
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}

@Composable
internal fun AiChoice.label(): String =
    when (this) {
        AiChoice.Mealie -> stringResource(R.string.ai_service_mealie)
        AiChoice.Claude -> stringResource(R.string.ai_service_claude)
        is AiChoice.Compatible -> service.name
        AiChoice.OtherAddress -> stringResource(R.string.ai_service_other)
    }

/** The AI as the settings name it: off, or the service it is had from, an address of the user's own by its host. */
@Composable
internal fun AiSettingsState.summary(): String =
    when {
        !on -> stringResource(R.string.settings_ai_off)
        AiChoice.of(setup) == AiChoice.OtherAddress -> setup.host ?: stringResource(R.string.ai_service_other)
        else -> AiChoice.of(setup).label()
    }

/** Whether a key is kept, missing where the service needs one, or not needed. */
private fun AiSettingsState.keyStatus(): Int =
    when {
        hasKey -> R.string.ai_key_saved
        setup.provider == AiProvider.Anthropic -> R.string.ai_key_missing
        else -> R.string.ai_key_optional
    }

/**
 * Whether Mealie's AI can be asked: Mealie connected, with an AI set up, which reads photos too, as
 * Mealie said when it was last asked; or what went wrong asking it again.
 */
@Composable
private fun mealieResult(state: AiSettingsUiState): String {
    val server = state.ai.server
    return when (val test = state.test) {
        ConnectionTest.Running -> stringResource(R.string.ai_test_running)
        is ConnectionTest.Failed -> stringResource(test.error.messageRes())
        else -> stringResource(server.mealieStatus())
    }
}

private fun ServerReading.mealieStatus(): Int =
    when {
        address == null -> R.string.ai_mealie_disconnected
        !ai -> R.string.ai_mealie_none
        aiPhotos -> R.string.ai_mealie_ready
        else -> R.string.ai_mealie_ready_no_photos
    }

/** What the test found: whether the service answered, and offers the model chosen. */
@Composable
private fun testResult(state: AiSettingsUiState): String {
    val model = state.ai.setup.model
    return when (val test = state.test) {
        ConnectionTest.None -> {
            stringResource(R.string.ai_test_hint)
        }

        ConnectionTest.Running -> {
            stringResource(R.string.ai_test_running)
        }

        is ConnectionTest.Failed -> {
            stringResource(test.error.messageRes())
        }

        is ConnectionTest.Answered -> {
            when {
                model.isBlank() -> stringResource(R.string.ai_test_no_model)
                model in test.models -> stringResource(R.string.ai_test_works)
                else -> stringResource(R.string.ai_test_model_missing)
            }
        }
    }
}

/** The address of a service of the user's own, kept only as a web address. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddressSheet(address: String, onSave: (String) -> Boolean, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(address) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val save = {
        if (onSave(text)) scope.hideThen(sheetState, onDismiss) else invalid = true
    }
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.ai_address), sheetState = sheetState) {
        LabeledTextField(
            value = text,
            onValueChange = {
                text = it
                invalid = false
            },
            label = null,
            placeholder = ADDRESS_EXAMPLE,
            supportingText = stringResource(if (invalid) R.string.ai_address_invalid else R.string.ai_address_hint),
            isError = invalid,
            modifier = Modifier.padding(horizontal = PageMargin),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        SheetFooter {
            PrimaryButton(
                stringResource(R.string.action_save),
                onClick = save,
                enabled = text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** How the address of a service on the home network looks. */
private const val ADDRESS_EXAMPLE = "http://192.168.1.20:11434/v1"

/**
 * The key, entered anew: it is never shown again once kept, and never kept in the screen's saved
 * state either, which Android writes to disk. A key kept can be taken away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeySheet(ai: AiSettingsState, onSave: (String) -> Unit, onRemove: () -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val key = remember { TextFieldState() }
    var shown by remember { mutableStateOf(false) }
    val save = {
        if (key.text.isNotBlank()) {
            onSave(key.text.toString())
            scope.hideThen(sheetState, onDismiss)
        }
    }
    val host = ai.setup.host ?: ai.setup.address
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.ai_key), sheetState = sheetState) {
        LabeledSecureTextField(
            state = key,
            label = stringResource(R.string.ai_key_label),
            supportingText =
                listOfNotNull(
                    stringResource(R.string.ai_key_hint, host),
                    stringResource(R.string.ai_key_replace_hint).takeIf { ai.hasKey },
                    stringResource(R.string.ai_address_in_clear).takeIf { ai.setup.sendsKeyInTheClear },
                ).joinToString(" "),
            isError = ai.setup.sendsKeyInTheClear,
            textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            trailingIcon = {
                IconButton(
                    if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                    stringResource(if (shown) R.string.ai_key_hide else R.string.ai_key_show),
                    { shown = !shown },
                )
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onKeyboardAction = { save() },
            modifier = Modifier.padding(horizontal = PageMargin),
        )
        if (ai.hasKey) {
            SheetAction(
                icon = R.drawable.ic_delete,
                label = stringResource(R.string.ai_key_remove),
                onClick = {
                    onRemove()
                    scope.hideThen(sheetState, onDismiss)
                },
                destructive = true,
                modifier = Modifier.padding(top = Space.s8),
            )
        }
        SheetFooter {
            PrimaryButton(
                stringResource(R.string.action_save),
                onClick = save,
                enabled = key.text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * The model: one of those the service offers, a tap away, or any name typed in, which also narrows
 * the list down. A service that offers none, or cannot say, leaves the name to type.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(model: String, models: ModelList, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf(model) }
    val choose = { name: String ->
        onSave(name)
        scope.hideThen(sheetState, onDismiss)
    }
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.ai_model), sheetState = sheetState) {
        LabeledTextField(
            value = text,
            onValueChange = { text = it },
            label = stringResource(R.string.ai_model_label),
            modifier = Modifier.padding(horizontal = PageMargin),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) choose(text) }),
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(top = Space.s16, bottom = Space.s8),
        ) {
            when (models) {
                ModelList.None, ModelList.Loading -> {
                    Note(stringResource(R.string.ai_model_loading))
                }

                is ModelList.Failed -> {
                    Note(stringResource(models.error.messageRes()) + " " + stringResource(R.string.ai_model_type))
                }

                is ModelList.Loaded -> {
                    val shown = models.models.filter { it.contains(text.trim(), ignoreCase = true) || text == model }
                    if (models.models.isEmpty()) Note(stringResource(R.string.ai_model_none))
                    Column(Modifier.selectableGroup()) {
                        shown.forEach { name ->
                            ChoiceRow(
                                label = name,
                                chosen = name == model,
                                modifier = Modifier.selectable(selected = name == model, role = Role.RadioButton) { choose(name) },
                            )
                        }
                    }
                }
            }
        }
        SheetFooter {
            PrimaryButton(stringResource(R.string.action_save), onClick = {
                choose(text)
            }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier = Modifier.padding(horizontal = PageMargin, vertical = Space.s8),
    )
}
