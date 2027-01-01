package app.aroma.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.data.ai.AiProvider
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class PrivacyActions(
    val onBack: (() -> Unit)? = {},
    val onOpen: (SettingsTopic) -> Unit = {},
    val onCheckUpdatesAtStartChange: (Boolean) -> Unit = {},
)

/** What leaves the phone as Aroma is set up now, with the way to change it; what never happens; and how the rest is kept. */
@Composable
internal fun PrivacyScreen(state: SettingsUiState, actions: PrivacyActions) {
    val ai =
        if (state.ai.on) {
            listOfNotNull(
                stringResource(R.string.privacy_ai_on, state.ai.summary()),
                stringResource(R.string.privacy_ai_names).takeIf { state.ai.setup.provider != AiProvider.Mealie },
            ).joinToString(" ")
        } else {
            stringResource(R.string.privacy_ai_off)
        }
    val address = state.sync.account?.address
    val host = address?.let { it.toHttpUrlOrNull()?.host ?: it }
    val mealie =
        when {
            host == null -> stringResource(R.string.privacy_mealie_off)
            state.ai.server.links -> stringResource(R.string.privacy_mealie_links, host)
            else -> stringResource(R.string.privacy_mealie_on, host)
        }
    TopicPage(SettingsTopic.Privacy, actions.onBack) {
        Text(stringResource(R.string.privacy_lead), AromaTheme.type.body, Modifier.padding(horizontal = PageMargin))
        Group(stringResource(R.string.privacy_out)) {
            Fact(R.string.privacy_imports, stringResource(R.string.privacy_imports_text))
            Separator()
            Fact(R.string.settings_ai, ai) { actions.onOpen(SettingsTopic.Ai) }
            Separator()
            Fact(R.string.settings_mealie, mealie) { actions.onOpen(SettingsTopic.Mealie) }
            Separator()
            SwitchRow(
                title = stringResource(R.string.settings_updates_at_start),
                description = stringResource(R.string.privacy_updates_text),
                checked = state.app.checkUpdatesAtStart,
                onCheckedChange = actions.onCheckUpdatesAtStartChange,
            )
        }
        Group(stringResource(R.string.privacy_never)) {
            Fact(R.string.privacy_no_tracking, stringResource(R.string.privacy_no_tracking_text))
        }
        Group(stringResource(R.string.privacy_kept)) {
            Fact(R.string.privacy_keys, stringResource(R.string.privacy_keys_text))
            Separator()
            Fact(R.string.privacy_photos, stringResource(R.string.privacy_photos_text))
            Separator()
            Fact(R.string.settings_backup, stringResource(R.string.privacy_backups_text)) { actions.onOpen(SettingsTopic.Backup) }
        }
    }
}

@Composable
private fun Fact(
    @StringRes title: Int,
    text: String,
    onClick: (() -> Unit)? = null,
) = SettingsRow(title = stringResource(title), description = text, onClick = onClick)
