package app.aroma.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Group
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.SwitchRow
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class PrivacyActions(
    val onBack: () -> Unit = {},
    val onOpenAi: () -> Unit = {},
    val onOpenMealie: () -> Unit = {},
    val onOpenBackup: () -> Unit = {},
    val onCheckUpdatesAtStartChange: (Boolean) -> Unit = {},
)

/** What leaves the phone as Aroma is set up now, with the way to change it; what never happens; and how the rest is kept. */
@Composable
internal fun PrivacyScreen(state: SettingsUiState, actions: PrivacyActions) {
    val ai = if (state.ai.on) stringResource(R.string.privacy_ai_on, state.ai.summary()) else stringResource(R.string.privacy_ai_off)
    val address = state.sync.account?.address
    val host = address?.let { it.toHttpUrlOrNull()?.host ?: it }
    val mealie =
        when {
            host == null -> stringResource(R.string.privacy_mealie_off)
            state.ai.server.links -> stringResource(R.string.privacy_mealie_links, host)
            else -> stringResource(R.string.privacy_mealie_on, host)
        }
    DetailPage(title = stringResource(R.string.settings_privacy), onBack = actions.onBack) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            Text(
                stringResource(R.string.privacy_lead),
                style = AromaTheme.type.body,
                color = AromaTheme.colors.inkSecondary,
                modifier = Modifier.padding(horizontal = Space.s4),
            )
            Group(stringResource(R.string.privacy_out)) {
                Fact(R.drawable.ic_globe, R.string.privacy_imports, stringResource(R.string.privacy_imports_text))
                Separator(start = SettingsTextEdge)
                Fact(R.drawable.ic_sparkle, R.string.settings_ai, ai, actions.onOpenAi)
                Separator(start = SettingsTextEdge)
                Fact(R.drawable.ic_sync, R.string.settings_mealie, mealie, actions.onOpenMealie)
                Separator(start = SettingsTextEdge)
                SwitchRow(
                    title = stringResource(R.string.settings_updates_at_start),
                    icon = R.drawable.ic_update,
                    description = stringResource(R.string.privacy_updates_text),
                    checked = state.app.checkUpdatesAtStart,
                    onCheckedChange = actions.onCheckUpdatesAtStartChange,
                )
            }
            Group(stringResource(R.string.privacy_never)) {
                Fact(R.drawable.ic_visibility_off, R.string.privacy_no_tracking, stringResource(R.string.privacy_no_tracking_text))
            }
            Group(stringResource(R.string.privacy_kept)) {
                Fact(R.drawable.ic_shield, R.string.privacy_keys, stringResource(R.string.privacy_keys_text))
                Separator(start = SettingsTextEdge)
                Fact(R.drawable.ic_photo_camera, R.string.privacy_photos, stringResource(R.string.privacy_photos_text))
                Separator(start = SettingsTextEdge)
                Fact(R.drawable.ic_archive, R.string.settings_backup, stringResource(R.string.privacy_backups_text), actions.onOpenBackup)
            }
        }
    }
}

@Composable
private fun Fact(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    text: String,
    onClick: (() -> Unit)? = null,
) {
    SettingsRow(title = stringResource(title), icon = icon, description = text, onClick = onClick)
}
