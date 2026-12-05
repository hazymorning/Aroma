package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncStatus
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SheetAction
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import java.time.Instant

data class MealieActions(
    val onBack: () -> Unit = {},
    val onAddressChange: (String) -> Unit = {},
    val onFind: () -> Unit = {},
    val onChangeServer: () -> Unit = {},
    val onUsernameChange: (String) -> Unit = {},
    val onToggleToken: () -> Unit = {},
    val onConnect: (String) -> Unit = {},
    val onConnectWithToken: (String) -> Unit = {},
    val onSyncNow: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onPhotosOfflineChange: (Boolean) -> Unit = {},
    val onReadLinksChange: (Boolean) -> Unit = {},
    val onDisconnect: (AfterDisconnect) -> Unit = {},
)

/**
 * Mealie: without a connection, what it does and the form that makes one; with one, the account, how
 * keeping in step goes, what Mealie reads for imports, and leaving it, with the choice of what stays
 * on the phone.
 */
@Composable
fun MealieScreen(state: MealieUiState, actions: MealieActions, modifier: Modifier = Modifier) {
    var disconnecting by rememberSaveable { mutableStateOf(false) }
    val account = state.status.account
    DetailPage(title = stringResource(R.string.mealie_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            if (account == null) {
                ConnectForm(state, actions)
            } else {
                Connected(account, state, actions) { disconnecting = true }
            }
            Spacer(Modifier.navigationBarsPadding().height(SectionGap))
        }
    }
    if (disconnecting && account != null) {
        DisconnectSheet(account.address, actions.onDisconnect) { disconnecting = false }
    }
}

@Composable
private fun ColumnScope.ConnectForm(state: MealieUiState, actions: MealieActions) {
    Note(stringResource(R.string.mealie_intro), Modifier.padding(top = HeaderGap))
    val server = state.server
    if (server == null) {
        LabeledTextField(
            value = state.address,
            onValueChange = actions.onAddressChange,
            label = stringResource(R.string.mealie_address),
            placeholder = stringResource(R.string.mealie_address_placeholder),
            // While an error says what went wrong, the hint makes room for it.
            supportingText = stringResource(R.string.mealie_address_hint).takeIf { state.error == null },
            isError = state.error != null,
            modifier = Modifier.padding(top = SectionGap),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onGo = { actions.onFind() }),
        )
        state.error?.let { error ->
            // Without a scheme, plain http is tried at home only: a server elsewhere without https needs it typed.
            val tryHttp =
                (error is AromaError.Certificate || error is AromaError.Offline) &&
                    !state.address.trim().startsWith("http", ignoreCase = true)
            ErrorNote(error, Modifier.padding(top = Space.s16), hint = stringResource(R.string.mealie_http_hint).takeIf { tryHttp })
        }
        PrimaryButton(
            text = stringResource(R.string.mealie_find),
            onClick = actions.onFind,
            enabled = state.address.isNotBlank(),
            loading = state.working,
            modifier = Modifier.fillMaxWidth().padding(top = Space.s24),
        )
        return
    }
    TonalBox(Modifier.padding(top = SectionGap), contentPadding = PaddingValues()) {
        SettingsRow(
            title = server.address,
            description = stringResource(R.string.mealie_server, server.version),
            trailing = { TextAction(stringResource(R.string.mealie_change_server), actions.onChangeServer) },
        )
    }
    val secret = remember(state.useToken) { TextFieldState() }
    var shown by remember(state.useToken) { mutableStateOf(false) }
    val connect = {
        val typed = secret.text.toString()
        if (typed.isNotBlank()) {
            if (state.useToken) {
                actions.onConnectWithToken(typed)
            } else {
                actions.onConnect(typed)
            }
        }
    }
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
        textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        trailingIcon = {
            IconButton(
                if (shown) R.drawable.ic_visibility_off else R.drawable.ic_visibility,
                stringResource(if (shown) R.string.ai_key_hide else R.string.ai_key_show),
                { shown = !shown },
            )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        onKeyboardAction = { connect() },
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
        enabled = state.useToken || state.username.isNotBlank(),
        loading = state.working,
        modifier = Modifier.fillMaxWidth().padding(top = Space.s24),
    )
    Note(stringResource(R.string.mealie_connect_note))
}

@Composable
private fun ColumnScope.Connected(account: SyncAccount, state: MealieUiState, actions: MealieActions, onDisconnect: () -> Unit) {
    val status = state.status
    TonalBox(Modifier.padding(top = HeaderGap), contentPadding = PaddingValues()) {
        SettingsRow(
            title = account.address,
            description =
                stringResource(R.string.mealie_account, account.user) + " · " + stringResource(R.string.mealie_version, account.version),
        )
    }
    Group(stringResource(R.string.mealie_sync_group)) {
        SettingsRow(
            title = stringResource(R.string.mealie_last_sync),
            value =
                when {
                    status.running -> stringResource(R.string.mealie_running)
                    status.lastSynced != null -> syncedAt(status.lastSynced)
                    else -> stringResource(R.string.mealie_never)
                },
            description = status.failure?.let { stringResource(it.messageRes()) },
            modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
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
            description = stringResource(R.string.mealie_photos_offline_hint),
            checked = status.photosOffline,
            onCheckedChange = actions.onPhotosOfflineChange,
        )
    }
    Note(stringResource(R.string.mealie_sync_note))
    Group(stringResource(R.string.mealie_import_group)) {
        SwitchRow(
            title = stringResource(R.string.mealie_read_links),
            description = stringResource(R.string.mealie_read_links_hint),
            checked = state.reading.links,
            onCheckedChange = actions.onReadLinksChange,
        )
    }
    Note(stringResource(if (state.reading.ai) R.string.mealie_ai_ready else R.string.mealie_ai_none))
    TonalBox(Modifier.padding(top = SectionGap), contentPadding = PaddingValues()) {
        SettingsRow(
            title = stringResource(R.string.mealie_disconnect),
            onClick = onDisconnect,
            chevron = false,
            titleColor = AromaTheme.colors.error,
        )
    }
}

private fun SyncFailure.messageRes(): Int =
    when (this) {
        SyncFailure.Unreachable -> R.string.mealie_failed_unreachable
        SyncFailure.SignedOut -> R.string.mealie_failed_signed_out
        SyncFailure.ServerError -> R.string.mealie_failed_server
    }

/** When the phone was last in step, with its day and time as the phone writes them. */
@Composable
private fun syncedAt(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

/** Leaving Mealie: what of Mealie's data stays on the phone, each choice saying what it does. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DisconnectSheet(address: String, onDisconnect: (AfterDisconnect) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val choose = { data: AfterDisconnect -> scope.hideThen(sheetState) { onDisconnect(data) } }
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.mealie_disconnect_title), sheetState = sheetState) {
        Text(
            text = stringResource(R.string.mealie_disconnect_text, address),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s16),
        )
        SheetAction(
            icon = R.drawable.ic_check,
            label = stringResource(R.string.mealie_keep),
            onClick = { choose(AfterDisconnect.KeepData) },
        )
        Hint(stringResource(R.string.mealie_keep_hint))
        SheetAction(
            icon = R.drawable.ic_delete,
            label = stringResource(R.string.mealie_remove),
            onClick = { choose(AfterDisconnect.RemoveData) },
            destructive = true,
        )
        Hint(stringResource(R.string.mealie_remove_hint))
        Spacer(Modifier.height(Space.s16))
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier = modifier.padding(top = Space.s12, start = Space.s4, end = Space.s4),
    )
}

/** What the action above does, under its label. */
@Composable
private fun Hint(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        color = AromaTheme.colors.inkSecondary,
        modifier = Modifier.padding(start = PageMargin + Glyph.control + Space.s16, end = PageMargin, bottom = Space.s12),
    )
}
