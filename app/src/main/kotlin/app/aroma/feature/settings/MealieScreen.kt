package app.aroma.feature.settings

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.data.sync.AfterDisconnect
import app.aroma.data.sync.FoundServer
import app.aroma.data.sync.SyncAccount
import app.aroma.data.sync.SyncFailure
import app.aroma.data.sync.SyncPause
import app.aroma.data.sync.SyncPhase
import app.aroma.data.sync.SyncProgress
import app.aroma.data.sync.SyncStopReason
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.ErrorNote
import app.aroma.ui.components.Group
import app.aroma.ui.components.LabeledSecureTextField
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.tabular

data class MealieActions(
    val onBack: () -> Unit = {},
    val onAddressChange: (String) -> Unit = {},
    val onFind: (String?) -> Unit = {},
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
    val status = state.status
    val account = status.account
    val pause = status.progress?.pause
    val needsSignIn = pause == SyncPause.Authentication || pause == SyncPause.ScopeChanged ||
        (status.progress == null && status.failure == SyncFailure.SignedOut)
    var signingInAgain by rememberSaveable(account?.address, account?.user) { mutableStateOf(false) }
    var moving by rememberSaveable(account?.address) { mutableStateOf(false) }
    LaunchedEffect(state.work != null) {
        if (state.work == null && state.error == null && state.address.isEmpty()) signingInAgain = false
    }
    val showingSignIn = account != null && signingInAgain
    val closeSignIn = {
        signingInAgain = false
        moving = false
        actions.onChangeServer()
    }
    BackHandler(enabled = showingSignIn, onBack = closeSignIn)
    DetailPage(
        title = stringResource(R.string.settings_mealie),
        onBack = if (showingSignIn) closeSignIn else actions.onBack,
    ) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            if (account == null || showingSignIn) {
                if (moving) Note(stringResource(R.string.mealie_move_note))
                else if (account == null) Note(stringResource(R.string.mealie_intro))
                if (state.server == null) FindServer(state, actions, if (moving) account?.address else null)
                else SignIn(state.server, actions = actions, state = state)
            } else {
                Connected(
                    account = account,
                    state = state,
                    actions = actions,
                    onSignInAgain = if (needsSignIn) {
                        {
                            moving = false
                            actions.onAddressChange(account.address)
                            signingInAgain = true
                        }
                    } else null,
                    onChangeAddress = {
                        moving = true
                        actions.onChangeServer()
                        actions.onAddressChange(account.address)
                        signingInAgain = true
                    },
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.FindServer(state: MealieUiState, actions: MealieActions, movingFrom: String?) {
    LabeledTextField(
        value = state.address,
        onValueChange = actions.onAddressChange,
        label = stringResource(R.string.mealie_address),
        placeholder = stringResource(R.string.mealie_address_placeholder),
        isError = state.error != null,
        modifier = Modifier.padding(top = SectionGap),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        onSubmit = { actions.onFind(movingFrom) },
    )
    state.error?.let { ErrorNote(it, Modifier.padding(top = Space.s16)) }
    PrimaryButton(
        text = stringResource(R.string.action_continue),
        onClick = { actions.onFind(movingFrom) },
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
private fun ColumnScope.Connected(
    account: SyncAccount,
    state: MealieUiState,
    actions: MealieActions,
    onSignInAgain: (() -> Unit)?,
    onChangeAddress: () -> Unit,

) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val status = state.status
    val progress = status.progress
    val pause = progress?.pause
    val waiting = pause?.resumesAutomatically == true || (progress != null && pause == null && !status.running)
    val summary = when {
        waiting -> R.string.mealie_sync_waiting
        pause == SyncPause.ScopeChanged -> R.string.mealie_sync_scope_changed
        pause != null || onSignInAgain != null -> R.string.mealie_sync_paused
        status.running -> R.string.mealie_running
        status.failure != null -> R.string.settings_mealie_failed
        else -> null
    }
    val (actionLabel, action) = when {
        onSignInAgain != null -> R.string.mealie_sync_sign_in_again to onSignInAgain
        pause == SyncPause.Manual -> R.string.mealie_sync_continue to actions.onSyncNow
        waiting || (pause == null && status.running) -> R.string.mealie_sync_pause to actions.onStop
        pause != null -> R.string.mealie_sync_try_again to actions.onSyncNow
        else -> R.string.mealie_sync_now to actions.onSyncNow
    }
    TonalBox(contentPadding = PaddingValues()) {
        SettingsRow(
            title = account.address,
            description = account.user + SEPARATOR + stringResource(R.string.mealie_server, account.version),
        )
    }
    Group(stringResource(R.string.mealie_sync_group)) {
        SettingsRow(
            title = stringResource(R.string.mealie_sync_last_success),
            description = status.lastSynced?.let { dateTime(it) } ?: stringResource(R.string.mealie_never),
        )
        if (summary != null) {
            Separator()
            val reason = pause?.messageRes(progress.stopReason) ?: status.failure?.messageRes().takeIf { progress == null }
            SettingsRow(
                title = stringResource(summary),
                description = reason?.let { stringResource(it) },
                modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            )
            if (pause == SyncPause.ScopeChanged) {
                SettingsRow(title = stringResource(R.string.mealie_sync_scope_disconnect))
            }
        }
        if (progress != null) {
            Separator()
            ProgressRows(progress)
        }
        Separator()
        SettingsRow(
            title = stringResource(actionLabel),
            onClick = action,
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
        SettingsRow(title = stringResource(R.string.mealie_move), onClick = onChangeAddress)
        Separator()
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

@Composable
private fun ProgressRows(progress: SyncProgress) {
    SettingsRow(title = stringResource(R.string.mealie_sync_phase))
    BoxWithConstraints(Modifier.padding(start = BoxPadding, end = BoxPadding, bottom = Space.s12)) {
        val style = AromaTheme.type.bodySmall
        val counterStyle = style.tabular()
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        Column {
            AnimatedContent(
                targetState = stringResource(progress.phase.labelRes()),
                transitionSpec = {
                    fadeIn(Motion.state(delayMillis = Motion.EDGE)) togetherWith fadeOut(Motion.edge()) using
                        SizeTransform(clip = false) { _, _ -> Motion.state() }
                },
                label = "mealieSyncPhase",
            ) { phase -> Text(phase, style = style) }

            val counters = listOf(
                R.plurals.mealie_sync_listed to progress.listed,
                R.plurals.mealie_sync_processed to progress.processed,
                R.plurals.mealie_sync_added to progress.added,
                R.plurals.mealie_sync_updated to progress.updated,
                R.plurals.mealie_sync_unchanged to progress.unchanged,
                // Older checkpoints only recorded the total number saved.
                R.plurals.mealie_sync_saved to progress.saved.takeIf { it > progress.added + progress.updated },
                R.plurals.mealie_sync_deferred to progress.deferred,
                R.plurals.mealie_sync_estimated to progress.estimated,
            )
            for ((resource, count) in counters) {
                key(resource) {
                    val positive = count?.takeIf { it > 0 }
                    AnimatedVisibility(visible = positive != null, enter = RoomOpens, exit = RoomCloses) {
                        var lastCount by remember { mutableIntStateOf(0) }
                        SideEffect { if (positive != null) lastCount = positive }
                        val visibleCount = positive ?: lastCount
                        val label = pluralStringResource(resource, visibleCount, visibleCount)
                        Box(Modifier.padding(top = Space.s4)) {
                            CounterLabel(label, counterStyle, measurer, width)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CounterLabel(label: String, style: TextStyle, measurer: TextMeasurer, maxWidth: Int) {
    val number = CounterNumber.find(label) ?: return Text(label, style = style)
    val size = measurer.measure(number.value, style, softWrap = false).size
    if (size.width > maxWidth) {
        // shortcut: wrap a figure wider than the column as text, upgrade if split figures need motion.
        Text(label, style = style)
        return
    }
    val placeholder = with(LocalDensity.current) {
        Placeholder(size.width.toSp(), size.height.toSp(), PlaceholderVerticalAlign.Center)
    }
    val text = buildAnnotatedString {
        append(label.substring(0, number.range.first))
        appendInlineContent("count", number.value)
        append(label.substring(number.range.last + 1))
    }
    val count = InlineTextContent(placeholder) { value ->
        Box(Modifier.clipToBounds().clearAndSetSemantics {}) {
            RollingText(value, style = style)
        }
    }
    androidx.compose.material3.Text(text, style = style, inlineContent = mapOf("count" to count))
}

private val CounterNumber = Regex("\\p{Nd}+")

internal val SyncPause.resumesAutomatically: Boolean
    get() = when (this) {
        SyncPause.WaitingForNetwork, SyncPause.Network, SyncPause.Android, SyncPause.Retry -> true
        else -> false
    }

private fun SyncPhase.labelRes(): Int = when (this) {
    SyncPhase.Organizers -> R.string.mealie_sync_phase_organizers
    SyncPhase.Catalog -> R.string.mealie_sync_phase_catalog
    SyncPhase.Incoming -> R.string.mealie_sync_phase_incoming
    SyncPhase.Missing -> R.string.mealie_sync_phase_missing
    SyncPhase.Outgoing -> R.string.mealie_sync_phase_outgoing
    SyncPhase.Ratings -> R.string.mealie_sync_phase_ratings
    SyncPhase.History -> R.string.mealie_sync_phase_history
    SyncPhase.Cookbooks -> R.string.mealie_sync_phase_cookbooks
    SyncPhase.Plan -> R.string.mealie_sync_phase_plan
    SyncPhase.Shopping -> R.string.mealie_sync_phase_shopping
    SyncPhase.Photos -> R.string.mealie_sync_phase_photos
}

private fun SyncPause.messageRes(stopReason: SyncStopReason?): Int = when (this) {
    SyncPause.Manual -> R.string.mealie_sync_pause_manual
    SyncPause.WaitingForNetwork -> R.string.mealie_sync_waiting_network
    SyncPause.Network -> if (stopReason == SyncStopReason.LostNetwork) {
        R.string.mealie_sync_android_lost_network
    } else {
        R.string.mealie_sync_pause_network
    }
    SyncPause.Android -> when (stopReason) {
        null, SyncStopReason.Unknown -> R.string.mealie_sync_pause_android_unknown
        SyncStopReason.DeviceState -> R.string.mealie_sync_pause_android_device_state
        SyncStopReason.AppCancelled -> R.string.mealie_sync_android_app_cancelled
        SyncStopReason.Preempted -> R.string.mealie_sync_android_preempted
        SyncStopReason.TimeLimit -> R.string.mealie_sync_android_time_limit
        SyncStopReason.LowBattery -> R.string.mealie_sync_android_low_battery
        SyncStopReason.NeedsCharging -> R.string.mealie_sync_android_needs_charging
        SyncStopReason.LostNetwork -> R.string.mealie_sync_android_lost_network
        SyncStopReason.NeedsIdle -> R.string.mealie_sync_android_needs_idle
        SyncStopReason.LowStorage -> R.string.mealie_sync_android_low_storage
        SyncStopReason.Quota -> R.string.mealie_sync_android_quota
        SyncStopReason.BackgroundRestricted -> R.string.mealie_sync_android_background_restricted
        SyncStopReason.AppStandby -> R.string.mealie_sync_android_app_standby
        SyncStopReason.UserStopped -> R.string.mealie_sync_android_user_stopped
        SyncStopReason.SystemProcessing -> R.string.mealie_sync_android_system_processing
        SyncStopReason.LaunchTimeChanged -> R.string.mealie_sync_android_launch_time_changed
        SyncStopReason.ForegroundServiceTimeout -> R.string.mealie_sync_android_foreground_timeout
    }
    SyncPause.Retry -> R.string.mealie_sync_pause_retry
    SyncPause.Authentication -> R.string.mealie_sync_pause_authentication
    SyncPause.ScopeChanged -> R.string.mealie_sync_pause_scope_changed
    SyncPause.Forbidden -> R.string.mealie_sync_pause_forbidden
    SyncPause.InvalidResponse -> R.string.mealie_sync_pause_invalid_response
    SyncPause.Storage -> R.string.mealie_sync_pause_storage
    SyncPause.AmbiguousCreate -> R.string.mealie_sync_pause_ambiguous_create
}

private fun SyncFailure.messageRes(): Int =
    when (this) {
        SyncFailure.Unreachable -> R.string.mealie_failed_unreachable
        SyncFailure.SignedOut -> R.string.mealie_failed_signed_out
        SyncFailure.ServerError -> R.string.mealie_failed_server
    }
