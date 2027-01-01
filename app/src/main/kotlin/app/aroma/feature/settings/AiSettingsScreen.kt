package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.aroma.R
import app.aroma.data.ai.AiProvider
import app.aroma.data.ai.AiSettingsState
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.DeleteDialog
import app.aroma.ui.components.Group
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.SelectRow
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetEnd
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.goneBelowHead
import app.aroma.ui.components.messageRes
import app.aroma.ui.components.rememberSearchResults
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

data class AiSettingsActions(
    val onBack: (() -> Unit)? = {},
    val onOnChange: (Boolean) -> Unit = {},
    val onChoose: (AiChoice) -> Unit = {},
    val onAddressChange: (String) -> Boolean = { true },
    val onKeyChange: (String) -> Unit = {},
    val onModelChange: (String) -> Unit = {},
    val onLoadModels: () -> Unit = {},
    val onTest: () -> Unit = {},
)

private enum class AiSheet { Service, Address, Key, Model }

@Composable
internal fun AiSettingsScreen(state: AiSettingsUiState, actions: AiSettingsActions) {
    var sheet by rememberSaveable { mutableStateOf<AiSheet?>(null) }
    val ai = state.ai
    val setup = ai.setup
    val inMealie = setup.provider == AiProvider.Mealie
    TopicPage(SettingsTopic.Ai, actions.onBack) {
        Group(title = null, first = true) {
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
            Separator()
            if (inMealie) {
                SettingsRow(
                    title = stringResource(R.string.ai_mealie),
                    value = stringResource(state.mealieStatus()),
                    description = (state.test as? ServiceAnswer.Failed)?.let { stringResource(it.error.messageRes()) },
                    modifier = Modifier.announcesChanges(),
                )
                if (ai.server.address != null) {
                    Separator()
                    ConnectionTest(state, actions)
                }
            } else {
                OwnService(state, actions, onOpen = { sheet = it })
            }
        }
        SmallNote(
            stringResource(if (inMealie) R.string.ai_privacy_mealie else R.string.ai_privacy),
            Modifier.padding(top = Space.s12),
        )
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
                    // Without its address the service can't be used.
                    if (choice == AiChoice.OtherAddress) sheet = AiSheet.Address
                },
                onDismiss = { if (sheet == AiSheet.Service) sheet = null },
            )
        }

        AiSheet.Address -> {
            AddressSheet(setup.address, actions.onAddressChange, onDismiss = { sheet = null })
        }

        AiSheet.Key -> {
            KeySheet(ai, actions.onKeyChange, onDismiss = { sheet = null })
        }

        AiSheet.Model -> {
            ModelSheet(state, actions, onDismiss = { sheet = null })
        }

        null -> {}
    }
}

@Composable
private fun ColumnScope.OwnService(state: AiSettingsUiState, actions: AiSettingsActions, onOpen: (AiSheet) -> Unit) {
    val setup = state.ai.setup
    if (setup.provider == AiProvider.OpenAiCompatible) {
        SettingsRow(
            title = stringResource(R.string.ai_address),
            value = if (setup.address.isBlank()) stringResource(R.string.ai_missing) else setup.address.asAddress(),
            description = stringResource(R.string.ai_address_in_clear).takeIf { setup.sendsKeyInTheClear },
            onClick = { onOpen(AiSheet.Address) },
        )
        Separator()
    }
    SettingsRow(
        title = stringResource(R.string.ai_key),
        value = stringResource(state.ai.keyStatus()),
        onClick = { onOpen(AiSheet.Key) },
    )
    Separator()
    SettingsRow(
        title = stringResource(R.string.ai_model),
        value = setup.model.ifBlank { stringResource(R.string.action_choose) },
        onClick = { onOpen(AiSheet.Model) },
    )
    Separator()
    ConnectionTest(state, actions, Modifier.announcesChanges(), said = state.test?.let { stringResource(it.result(setup.model)) })
}

@Composable
private fun ConnectionTest(state: AiSettingsUiState, actions: AiSettingsActions, modifier: Modifier = Modifier, said: String? = null) {
    SettingsRow(
        title = stringResource(R.string.ai_test),
        description = said,
        onClick = actions.onTest.takeIf { state.test != ServiceAnswer.Waiting },
        acts = true,
        modifier = modifier,
    )
}

@Composable
@ReadOnlyComposable
private fun AiChoice.label(): String =
    when (setup.provider) {
        AiProvider.Mealie -> stringResource(R.string.settings_mealie)
        AiProvider.Anthropic -> stringResource(R.string.ai_service_claude)
        AiProvider.OpenAiCompatible -> setup.service?.name ?: stringResource(R.string.ai_service_other)
    }

/** A service Aroma does not know goes by its server. */
@Composable
@ReadOnlyComposable
internal fun AiSettingsState.summary(): String {
    val choice = AiChoice.of(setup)
    return when {
        !on -> stringResource(R.string.settings_ai_off)
        choice == AiChoice.OtherAddress -> setup.host ?: choice.label()
        else -> choice.label()
    }
}

@StringRes
private fun AiSettingsState.keyStatus(): Int =
    when {
        hasKey -> R.string.ai_key_saved
        setup.provider == AiProvider.Anthropic -> R.string.ai_missing
        else -> R.string.ai_key_optional
    }

/** As of the last time Mealie was asked. The row below asks again. */
@StringRes
private fun AiSettingsUiState.mealieStatus(): Int =
    when {
        test == ServiceAnswer.Waiting -> R.string.ai_test_running
        ai.server.address == null -> R.string.settings_mealie_off
        !ai.server.ai -> R.string.ai_mealie_none
        ai.server.aiPhotos -> R.string.ai_mealie_ready
        else -> R.string.ai_mealie_ready_no_photos
    }

/** Of the connection test, which also says whether the service has the [model] chosen. */
@StringRes
private fun ServiceAnswer.result(model: String): Int =
    when {
        this == ServiceAnswer.Waiting -> R.string.ai_test_running
        this is ServiceAnswer.Failed -> error.messageRes()
        model.isBlank() -> R.string.ai_test_no_model
        this is ServiceAnswer.Models && model in names -> R.string.ai_test_works
        else -> R.string.ai_test_model_missing
    }

/** [onSave] says no to an address that is not a web address. */
@Composable
private fun AddressSheet(address: String, onSave: (String) -> Boolean, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf<String?>(null) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val text = typed ?: address
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ai_address)) { hideThen ->
        val save = {
            if (onSave(text)) hideThen(onDismiss) else invalid = true
        }
        SheetGroups(
            button = {
                SheetButton(
                    text = stringResource(R.string.action_save),
                    onClick = save,
                    enabled = text.isNotBlank(),
                    missing = stringResource(R.string.server_address_missing),
                )
            },
        ) {
            LabeledTextField(
                value = text,
                onValueChange = {
                    typed = it
                    invalid = false
                },
                label = null,
                placeholder = OLLAMA_AT_HOME,
                spokenName = stringResource(R.string.ai_address),
                supportingText = stringResource(if (invalid) R.string.ai_address_invalid else R.string.ai_address_hint),
                isError = invalid,
                modifier = Modifier.padding(horizontal = PageMargin),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                onSubmit = save,
            )
        }
    }
}

private const val OLLAMA_AT_HOME = "http://192.168.1.20:11434/v1"

/** The key saved is never shown again, and one being typed is never written to the phone's storage. */
@Composable
private fun KeySheet(ai: AiSettingsState, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val key = remember { TextFieldState() }
    var removing by rememberSaveable { mutableStateOf(false) }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ai_key)) { hideThen ->
        val save = {
            if (key.text.isNotBlank()) {
                onSave(key.text.toString())
                hideThen(onDismiss)
            }
        }
        SheetGroups(
            button = {
                SheetButton(
                    text = stringResource(R.string.action_save),
                    onClick = save,
                    enabled = key.text.isNotBlank(),
                    missing = stringResource(R.string.ai_key_missing),
                )
            },
        ) {
            LabeledSecureTextField(
                state = key,
                label = null,
                placeholder = stringResource(R.string.ai_key_label),
                supportingText =
                    listOfNotNull(
                        stringResource(R.string.ai_key_hint, ai.setup.host ?: ai.setup.address),
                        stringResource(R.string.ai_key_replace_hint).takeIf { ai.hasKey },
                        stringResource(R.string.ai_address_in_clear).takeIf { ai.setup.sendsKeyInTheClear },
                    ).joinToString(" "),
                isError = ai.setup.sendsKeyInTheClear,
                onDone = save,
                modifier = Modifier.padding(horizontal = PageMargin),
            )
            if (ai.hasKey) {
                SheetEnd(R.drawable.ic_delete, stringResource(R.string.ai_key_remove), destructive = true) { removing = true }
            }
        }
        if (removing) {
            DeleteDialog(
                title = stringResource(R.string.ai_key_remove_title),
                text = stringResource(R.string.ai_key_remove_message),
                onDelete = {
                    onSave("")
                    hideThen(onDismiss)
                },
                onDismiss = { removing = false },
                confirmLabel = stringResource(R.string.action_remove),
            )
        }
    }
}

/** What is typed narrows the list down, and can itself be a model the service does not list. */
@Composable
private fun ModelSheet(state: AiSettingsUiState, actions: AiSettingsActions, onDismiss: () -> Unit) {
    val model = state.ai.setup.model
    var text by rememberSaveable { mutableStateOf(model) }
    val listed = (state.models as? ServiceAnswer.Models)?.names.orEmpty().distinct()
    val note =
        when (val models = state.models) {
            null, ServiceAnswer.Waiting -> stringResource(R.string.ai_model_loading)
            is ServiceAnswer.Failed -> stringResource(models.error.messageRes()) + " " + stringResource(R.string.ai_model_type)
            is ServiceAnswer.Models -> stringResource(R.string.ai_model_none).takeIf { listed.isEmpty() }
        }
    LaunchedEffect(Unit) { actions.onLoadModels() }
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.ai_model)) { hideThen ->
        val choose = { name: String ->
            actions.onModelChange(name)
            hideThen(onDismiss)
        }
        LabeledTextField(
            value = text,
            onValueChange = { text = it },
            label = null,
            placeholder = stringResource(R.string.ai_model_label),
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s8, bottom = Space.s16),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onSubmit = { if (text.isNotBlank()) choose(text) },
        )
        if (note != null) SmallNote(note, Modifier.padding(vertical = Space.s8))
        val list = rememberSearchResults(text)
        LazyColumn(Modifier.weight(1f, fill = false).goneBelowHead(list::scrolledBeneath).selectableGroup(), state = list) {
            items(listed.filter { text == model || it.contains(text.trim(), ignoreCase = true) }, key = { it }) { name ->
                SelectRow(name, selected = name == model, onSelect = { choose(name) })
            }
        }
        SheetFooter(more = list::canScrollForward) {
            SheetButton(
                text = stringResource(R.string.action_save),
                onClick = { choose(text) },
                enabled = text.isNotBlank(),
                missing = stringResource(R.string.ai_model_missing),
            )
        }
    }
}
