package app.aroma.feature.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.SettingsTextEdge
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class PrivacyActions(
    val onBack: () -> Unit = {},
    val onOpenAi: () -> Unit = {},
    val onOpenMealie: () -> Unit = {},
    val onOpenBackup: () -> Unit = {},
    val onCheckUpdatesAtStartChange: (Boolean) -> Unit = {},
)

/**
 * What leaves the phone, as it is set up now, each with the way to change it; what never happens; and
 * how Aroma keeps what stays. [mealieReadsLinks] tells whether links Aroma can't read go to Mealie.
 */
@Composable
fun PrivacyScreen(state: SettingsUiState, mealieReadsLinks: Boolean, actions: PrivacyActions, modifier: Modifier = Modifier) {
    val mealie =
        state.sync.account
            ?.address
            ?.let { it.toHttpUrlOrNull()?.host ?: it }
    DetailPage(title = stringResource(R.string.privacy_title), onBack = actions.onBack, modifier = modifier) {
        Column(Modifier.padding(horizontal = PageMargin)) {
            Text(
                stringResource(R.string.privacy_lead),
                style = AromaTheme.type.body,
                color = AromaTheme.colors.inkSecondary,
                modifier = Modifier.padding(top = HeaderGap, start = Space.s4, end = Space.s4),
            )
            Group(stringResource(R.string.privacy_out)) {
                Fact(R.drawable.ic_globe, R.string.privacy_imports, stringResource(R.string.privacy_imports_text))
                Separator(start = SettingsTextEdge)
                Fact(
                    R.drawable.ic_sparkle,
                    R.string.settings_ai,
                    if (state.ai.on) {
                        stringResource(
                            R.string.privacy_ai_on,
                            state.ai.summary(),
                        )
                    } else {
                        stringResource(R.string.privacy_ai_off)
                    },
                    actions.onOpenAi,
                )
                Separator(start = SettingsTextEdge)
                Fact(
                    R.drawable.ic_sync,
                    R.string.settings_mealie,
                    when {
                        mealie == null -> stringResource(R.string.privacy_mealie_off)
                        mealieReadsLinks -> stringResource(R.string.privacy_mealie_links, mealie)
                        else -> stringResource(R.string.privacy_mealie_on, mealie)
                    },
                    actions.onOpenMealie,
                )
                Separator(start = SettingsTextEdge)
                SwitchRow(
                    title = stringResource(R.string.settings_updates_at_start),
                    icon = R.drawable.ic_update,
                    description = stringResource(R.string.privacy_updates_text),
                    checked = state.checkUpdatesAtStart,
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

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}
