package app.aroma.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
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
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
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

private enum class AiSheet { Service, Address, Key, Model }

/** Either a service with the user's own key or the connected Mealie's AI, plus a note on what is sent. */
@Composable
fun AiSettingsScreen(state: AiSettingsUiState, actions: AiSettingsActions, modifier: Modifier = Modifier) {
    var sheet by rememberSaveable { mutableStateOf<AiSheet?>(null) }
    val ai = state.ai
    val setup = ai.setup
    DetailPage(title = stringResource(R.string.ai_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            TonalBox(contentPadding = PaddingValues()) {
                SwitchRow(
                    title = stringResource(R.string.ai_use),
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
                        value = mealieStatus(state),
                        description = (state.test as? ConnectionTest.Failed)?.let { stringResource(it.error.messageRes()) },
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
                    // A custom service is unusable without an address, so ask for it first.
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

/** Rows for a service used with the user's own key; only OpenAI-compatible ones have an address. */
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

/** Summary for the settings row; a custom address shows as its host. */
@Composable
internal fun AiSettingsState.summary(): String =
    when {
        !on -> stringResource(R.string.settings_ai_off)
        AiChoice.of(setup) == AiChoice.OtherAddress -> setup.host ?: stringResource(R.string.ai_service_other)
        else -> AiChoice.of(setup).label()
    }

private fun AiSettingsState.keyStatus(): Int =
    when {
        hasKey -> R.string.ai_key_saved
        setup.provider == AiProvider.Anthropic -> R.string.ai_key_missing
        else -> R.string.ai_key_optional
    }

/** Mealie's AI status as of the last check; tapping the row checks again. */
@Composable
private fun mealieStatus(state: AiSettingsUiState): String {
    val server = state.ai.server
    return stringResource(
        when {
            state.test == ConnectionTest.Running -> R.string.ai_test_running
            server.address == null -> R.string.ai_mealie_disconnected
            !server.ai -> R.string.ai_mealie_none
            server.aiPhotos -> R.string.ai_mealie_ready
            else -> R.string.ai_mealie_ready_no_photos
        },
    )
}

/** Also reports whether the service offers the chosen model. */
@Composable
private fun testResult(state: AiSettingsUiState): String? {
    val model = state.ai.setup.model
    return when (val test = state.test) {
        ConnectionTest.None -> {
            null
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

/** [onSave] returns false for an address that is not a web URL. */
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
        SheetGroups(
            button = {
                PrimaryButton(
                    stringResource(R.string.action_save),
                    onClick = save,
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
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
        }
    }
}

/** A typical self-hosted address on the home network, using Ollama's default port. */
private const val ADDRESS_EXAMPLE = "http://192.168.1.20:11434/v1"

/** The key is never shown again and never put in saved state, which Android writes to disk. */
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
        SheetGroups(
            button = {
                PrimaryButton(
                    stringResource(R.string.action_save),
                    onClick = save,
                    enabled = key.text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column {
                // The sheet's title names the field, so its own name stands inside it.
                LabeledSecureTextField(
                    state = key,
                    label = null,
                    placeholder = stringResource(R.string.ai_key_label),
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
                    keyboardOptions =
                        KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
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
            }
        }
    }
}

/** Typing filters the offered models; any name can be entered when the service lists none. */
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
        SheetGroups(
            button = {
                PrimaryButton(
                    stringResource(R.string.action_save),
                    onClick = { choose(text) },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
        ) {
            Column {
                LabeledTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = null,
                    placeholder = stringResource(R.string.ai_model_label),
                    modifier = Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s16),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) choose(text) }),
                )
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
