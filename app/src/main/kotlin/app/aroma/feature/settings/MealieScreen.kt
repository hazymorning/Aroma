package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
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
import app.aroma.core.format.SEPARATOR
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncFailure
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.Group
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

data class MealieActions(
    val onBack: () -> Unit = {},
    val onAddressChange: (String) -> Unit = {},
    val onFind: () -> Unit = {},
    val onChangeServer: () -> Unit = {},
    val onUsernameChange: (String) -> Unit = {},
    val onToggleToken: () -> Unit = {},
    val onConnect: (String) -> Unit = {},
    val onSyncNow: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onPhotosOfflineChange: (Boolean) -> Unit = {},
    val onReadLinksChange: (Boolean) -> Unit = {},
    val onDisconnect: (AfterDisconnect) -> Unit = {},
)

@Composable
internal fun MealieScreen(state: MealieUiState, actions: MealieActions) {
    DetailPage(title = stringResource(R.string.settings_mealie), onBack = actions.onBack) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            val account = state.status.account
            if (account != null) {
                Connected(account, state, actions)
            } else {
                Note(stringResource(R.string.mealie_intro))
                if (state.server == null) FindServer(state, actions) else SignIn(state.server, state, actions)
            }
        }
    }
}

@Composable
private fun ColumnScope.FindServer(state: MealieUiState, actions: MealieActions) {
    LabeledTextField(
        value = state.address,
        onValueChange = actions.onAddressChange,
        label = stringResource(R.string.mealie_address),
        placeholder = stringResource(R.string.mealie_address_placeholder),
        isError = state.error != null,
        modifier = Modifier.padding(top = SectionGap),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        onSubmit = actions.onFind,
    )
    state.error?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    PrimaryButton(
        text = stringResource(R.string.action_continue),
        onClick = actions.onFind,
        enabled = state.address.isNotBlank(),
        loading = state.work != null,
        modifier = Modifier.fillMaxWidth().padding(top = Space.s24),
    )
}

@Composable
private fun ColumnScope.SignIn(server: FoundServer, state: MealieUiState, actions: MealieActions) {
    TonalBox(Modifier.padding(top = SectionGap), contentPadding = PaddingValues()) {
        SettingsRow(
            title = server.address,
            description = stringResource(R.string.mealie_server, server.version),
            trailing = { TextAction(stringResource(R.string.action_change), actions.onChangeServer) },
        )
    }
    if (server.inTheClear) {
        ErrorNote(
            title = stringResource(R.string.mealie_in_clear_title),
            message = stringResource(R.string.mealie_in_clear),
            modifier = Modifier.padding(top = Space.s16),
        )
    } else if (server.address.startsWith("http://", ignoreCase = true)) {
        Note(stringResource(R.string.mealie_home_in_clear))
    }
    val secret = remember(state.useToken) { TextFieldState() }
    val complete = secret.text.isNotBlank() && (state.useToken || state.username.isNotBlank())
    val connect = { if (complete) actions.onConnect(secret.text.toString()) }
    if (!state.useToken) {
        LabeledTextField(
            value = state.username,
            onValueChange = actions.onUsernameChange,
            label = stringResource(R.string.mealie_username),
            modifier = Modifier.padding(top = SectionGap),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
    }
    LabeledSecureTextField(
        state = secret,
        label = stringResource(if (state.useToken) R.string.mealie_token else R.string.mealie_password),
        supportingText = stringResource(R.string.mealie_token_hint).takeIf { state.useToken },
        isError = state.error != null,
        onDone = connect,
        modifier = Modifier.padding(top = Space.s16),
    )
    if (server.passwordSignIn) {
        TextAction(
            text = stringResource(if (state.useToken) R.string.mealie_use_password else R.string.mealie_use_token),
            onClick = actions.onToggleToken,
            modifier = Modifier.padding(top = Space.s8),
        )
    }
    state.error?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    PrimaryButton(
        text = stringResource(R.string.mealie_connect),
        onClick = connect,
        enabled = complete,
        loading = state.work != null,
        modifier = Modifier.fillMaxWidth().padding(top = Space.s24),
    )
    Note(stringResource(R.string.mealie_connect_note))
}

@Composable
private fun ColumnScope.Connected(account: SyncAccount, state: MealieUiState, actions: MealieActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val status = state.status
    TonalBox(contentPadding = PaddingValues()) {
        SettingsRow(
            title = account.address,
            description = account.user + SEPARATOR + stringResource(R.string.mealie_server, account.version),
        )
    }
    Group(stringResource(R.string.mealie_sync_group)) {
        SettingsRow(
            title = stringResource(R.string.mealie_last_sync),
            value =
                when {
                    status.running -> stringResource(R.string.mealie_running)
                    status.lastSynced != null -> dateTime(status.lastSynced)
                    else -> stringResource(R.string.mealie_never)
                },
            description = status.failure?.let { stringResource(it.messageRes()) },
            modifier = Modifier.announcesChanges(),
        )
        Separator()
        SettingsRow(
            title = stringResource(if (status.running) R.string.mealie_stop else R.string.mealie_sync_now),
            onClick = if (status.running) actions.onStop else actions.onSyncNow,
            chevron = false,
            titleColor = AromaTheme.colors.accent,
        )
        Separator()
        SwitchRow(
            title = stringResource(R.string.mealie_photos_offline),
            checked = status.photosOffline,
            onCheckedChange = actions.onPhotosOfflineChange,
        )
        Separator()
        SwitchRow(
            title = stringResource(R.string.mealie_read_links),
            checked = state.reading.links,
            onCheckedChange = actions.onReadLinksChange,
        )
    }
    TonalBox(Modifier.padding(top = SectionGap), contentPadding = PaddingValues()) {
        val busy = state.work == MealieWork.Disconnecting
        SettingsRow(
            title = stringResource(R.string.mealie_disconnect),
            description = stringResource(R.string.mealie_disconnecting).takeIf { busy },
            onClick = if (busy) null else ({ asking = true }),
            chevron = false,
            modifier = Modifier.announcesChanges(),
        )
    }
    state.error?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    if (asking) {
        KeepOrDeleteSheet(
            title = stringResource(R.string.mealie_disconnect_title),
            text = stringResource(R.string.mealie_disconnect_text, account.address),
            keep =
                DataChoice(R.drawable.ic_check, R.string.mealie_keep, R.string.mealie_keep_hint) {
                    actions.onDisconnect(AfterDisconnect.KeepData)
                },
            delete =
                DataChoice(R.drawable.ic_delete, R.string.mealie_remove, R.string.mealie_remove_hint) {
                    actions.onDisconnect(AfterDisconnect.RemoveData)
                },
            onDismiss = { asking = false },
        )
    }
}

@StringRes
private fun SyncFailure.messageRes(): Int =
    when (this) {
        SyncFailure.Unreachable -> R.string.mealie_failed_unreachable
        SyncFailure.SignedOut -> R.string.mealie_failed_signed_out
        SyncFailure.ServerError -> R.string.mealie_failed_server
        SyncFailure.Refused -> R.string.mealie_failed_refused
        SyncFailure.DeviceFull -> R.string.error_full_message
    }
