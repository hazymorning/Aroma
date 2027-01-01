package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.NO_BREAK_SPACE
import app.aroma.ui.components.Card
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import java.time.Instant

/** The pages inside the settings. */
enum class SettingsTopic(
    @param:StringRes val title: Int,
) {
    Backup(R.string.settings_backup),
    Mealie(R.string.settings_mealie),
    Privacy(R.string.settings_privacy),
    Organizers(R.string.organizers_title),
    Ai(R.string.settings_ai),
    Licenses(R.string.settings_licenses),
}

/** Beside the list, which stays in view, a page has no way back. */
@Composable
internal fun TopicPage(topic: SettingsTopic, onBack: (() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    val besideList = onBack == null
    DetailPage(
        title = stringResource(topic.title),
        onBack = onBack,
        width = if (besideList) BesideListWidth else ReadingWidth,
        columnAlignment = if (besideList) Alignment.Start else Alignment.CenterHorizontally,
        titleInBar = !besideList && LocalWindowLayout.current.shortHeight,
        content = content,
    )
}

/** As wide as an open shopping list. With 600 dp a window of 1280 dp would have a narrow empty strip at its side. */
private val BesideListWidth = 720.dp

/** When something was last done, and below it the buttons that do it now. */
@Composable
internal fun StatusCard(title: String, status: String, problem: String?, actions: @Composable ColumnScope.() -> Unit) {
    val type = AromaTheme.type
    Card(Modifier.fillMaxWidth().padding(horizontal = BarMargin)) {
        Column(Modifier.announcesChanges()) {
            Text(title, type.bodySmall)
            Text(status, type.numeral, Modifier.padding(top = SubtitleGap))
            if (problem != null) Text(problem, type.bodySmall, Modifier.padding(top = Space.s8), color = AromaTheme.colors.error)
        }
        actions()
    }
}

/** One of the ways on in a sheet, with an [icon] for what it does. */
@Composable
internal fun DataChoice(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    @StringRes hint: Int,
    onChoose: () -> Unit,
) {
    SettingsRow(
        title = stringResource(label),
        icon = icon,
        description = stringResource(hint),
        onClick = onChoose,
        acts = true,
    )
}

/** The one that deletes what is on the device. It comes last, away from the others. */
@Composable
internal fun DeletingChoice(
    @StringRes label: Int,
    @StringRes hint: Int,
    onChoose: () -> Unit,
) {
    SettingsRow(
        title = stringResource(label),
        modifier = Modifier.padding(top = Space.s24),
        icon = R.drawable.ic_delete,
        description = stringResource(hint),
        onClick = onChoose,
        acts = true,
        titleColor = AromaTheme.colors.error,
    )
}

@Composable
@ReadOnlyComposable
internal fun dateTime(at: Instant): String = date(at, DateUtils.FORMAT_SHOW_TIME)

/** Always with the year, which [dateTime] leaves out as long as it is this one. */
@Composable
@ReadOnlyComposable
internal fun dateWithYear(at: Instant): String = date(at, DateUtils.FORMAT_SHOW_YEAR).replace(' ', NO_BREAK_SPACE)

@Composable
@ReadOnlyComposable
private fun date(at: Instant, more: Int): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or more,
    )

/** Lets it break only after a slash and before a dot or a colon. Elsewhere its first line could pass for another address. */
internal fun String.asAddress(): String = replace("-", "-\u2060").replace(AddressBreak, "\u200B")

private val AddressBreak = Regex("""(?<=/)(?!/|$)|(?=[.:](?!//))""")
