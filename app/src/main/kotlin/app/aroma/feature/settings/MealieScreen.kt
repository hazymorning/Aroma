package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.Card
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.Group
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressLine
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetTop
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.scrollsInSheet
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space

data class MealieActions(
    val onBack: (() -> Unit)? = {},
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
    TopicPage(SettingsTopic.Mealie, actions.onBack) {
        val account = state.status.account
        if (account != null) {
            Connected(account, state, actions)
        } else {
            Column(Modifier.padding(horizontal = PageMargin)) {
                Text(stringResource(R.string.mealie_intro), AromaTheme.type.body)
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
    Column(Modifier.padding(top = Space.s24)) {
        SheetButton(
            text = stringResource(R.string.action_continue),
            onClick = actions.onFind,
            enabled = state.address.isNotBlank(),
            loading = state.work != null,
            missing = stringResource(R.string.server_address_missing),
        )
    }
}

@Composable
private fun ColumnScope.SignIn(server: FoundServer, state: MealieUiState, actions: MealieActions) {
    Card(Modifier.fillMaxWidth().padding(top = Space.s24), contentPadding = PaddingValues(horizontal = CardPadding, vertical = Space.s12)) {
        AddressRow(server.address, stringResource(R.string.mealie_server, server.version)) {
            TextAction(stringResource(R.string.action_change), actions.onChangeServer)
        }
    }
    if (server.inTheClear) {
        ErrorNote(
            title = stringResource(R.string.mealie_in_clear_title),
            message = stringResource(R.string.mealie_in_clear),
            modifier = Modifier.padding(top = Space.s16),
        )
    } else if (server.address.startsWith("http://", ignoreCase = true)) {
        FormNote(stringResource(R.string.mealie_home_in_clear))
    }
    val secret = remember(state.useToken) { TextFieldState() }
    val complete = secret.text.isNotBlank() && (state.useToken || state.username.isNotBlank())
    val connect = { if (complete) actions.onConnect(secret.text.toString()) }
    if (!state.useToken) {
        LabeledTextField(
            value = state.username,
            onValueChange = actions.onUsernameChange,
            label = stringResource(R.string.mealie_username),
            modifier = Modifier.padding(top = Space.s32),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
    }
    LabeledSecureTextField(
        state = secret,
        label = stringResource(if (state.useToken) R.string.mealie_token else R.string.mealie_password),
        supportingText = stringResource(R.string.mealie_token_hint).takeIf { state.useToken },
        isError = state.error != null,
        onDone = connect,
        modifier = Modifier.padding(top = Space.s24),
    )
    if (server.passwordSignIn) {
        TextAction(
            text = stringResource(if (state.useToken) R.string.mealie_use_password else R.string.mealie_use_token),
            onClick = actions.onToggleToken,
            modifier = Modifier.padding(top = Space.s8),
        )
    }
    state.error?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    Column(Modifier.padding(top = Space.s24)) {
        SheetButton(
            text = stringResource(R.string.mealie_connect),
            onClick = connect,
            enabled = complete,
            loading = state.work != null,
            missing =
                stringResource(
                    when {
                        state.useToken -> R.string.mealie_token_missing
                        state.username.isBlank() -> R.string.mealie_username_missing
                        else -> R.string.mealie_password_missing
                    },
                ),
        )
    }
    FormNote(stringResource(R.string.mealie_connect_note))
}

/** The [action] stands across from the address, or below it where the two don't fit on one line. */
@Composable
private fun AddressRow(address: String, note: String, modifier: Modifier = Modifier, action: @Composable () -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = AcrossOrBelow, itemVerticalAlignment = Alignment.CenterVertically) {
        Column {
            Text(address.asAddress(), AromaTheme.type.body)
            Text(note, AromaTheme.type.bodySmall)
        }
        action()
    }
}

private val AcrossOrBelow =
    object : Arrangement.Horizontal by Arrangement.SpaceBetween {
        override val spacing = Space.s16
    }

@Composable
private fun FormNote(text: String) = Text(text, AromaTheme.type.bodySmall, Modifier.padding(top = Space.s16))

@Composable
private fun ColumnScope.Connected(account: SyncAccount, state: MealieUiState, actions: MealieActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val status = state.status
    StatusCard(
        title = stringResource(R.string.mealie_last_sync),
        status =
            when {
                status.running -> stringResource(R.string.mealie_running)
                status.lastSynced != null -> dateTime(status.lastSynced)
                else -> stringResource(R.string.mealie_never)
            },
        problem = status.failure?.let { stringResource(it.messageRes()) },
    ) {
        val sync = Modifier.fillMaxWidth().padding(top = Space.s24)
        if (status.running) {
            status.progress?.let { (done, total) ->
                ProgressLine({ done / total.toFloat() }, Modifier.fillMaxWidth().padding(top = Space.s24))
                // Not read aloud by itself, as it changes every few seconds for as long as the sync takes.
                Text(stringResource(R.string.mealie_loading, done, total), AromaTheme.type.meta, Modifier.padding(top = Space.s8))
            }
            SecondaryButton(stringResource(R.string.mealie_stop), actions.onStop, sync)
        } else {
            PrimaryButton(stringResource(R.string.mealie_sync_now), actions.onSyncNow, sync)
        }
    }
    Group(stringResource(R.string.mealie_server_group)) {
        val busy = state.work == MealieWork.Disconnecting
        AddressRow(
            address = account.address,
            note =
                if (busy) {
                    stringResource(R.string.mealie_disconnecting)
                } else {
                    account.user + SEPARATOR + stringResource(R.string.mealie_server, account.version)
                },
            modifier =
                Modifier
                    .announcesChanges()
                    .heightIn(min = RowHeight.oneLine)
                    .padding(horizontal = CardPadding, vertical = Space.s12),
        ) { if (!busy) TextAction(stringResource(R.string.mealie_disconnect), onClick = { asking = true }) }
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
    state.error?.let { ErrorNote(it, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16)) }
    if (asking) DisconnectSheet(actions.onDisconnect, onDismiss = { asking = false })
}

/** Deleting asks nothing more here, because everything stays in Mealie. */
@Composable
private fun DisconnectSheet(onDisconnect: (AfterDisconnect) -> Unit, onDismiss: () -> Unit) {
    AromaBottomSheet(onDismiss = onDismiss, title = stringResource(R.string.mealie_disconnect_title)) { hideThen ->
        val disconnect = { then: AfterDisconnect ->
            hideThen {
                onDisconnect(then)
                onDismiss()
            }
        }
        Column(Modifier.scrollsInSheet().padding(top = SheetTop, bottom = Space.s16)) {
            Text(
                stringResource(R.string.mealie_disconnect_text),
                AromaTheme.type.body,
                Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s12),
                color = AromaTheme.colors.inkSecondary,
            )
            DataChoice(R.drawable.ic_archive, R.string.mealie_keep, R.string.mealie_keep_hint) { disconnect(AfterDisconnect.KeepData) }
            DeletingChoice(R.string.mealie_remove, R.string.mealie_remove_hint) { disconnect(AfterDisconnect.RemoveData) }
        }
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
