package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.SheetAction
import app.aroma.ui.components.Text
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import java.time.Instant

@Composable
internal fun Note(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        modifier = Modifier.padding(top = Space.s12, start = Space.s4, end = Space.s4),
    )
}

internal class DataChoice(
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int,
    @param:StringRes val hint: Int,
    val onChoose: () -> Unit,
)

@Composable
internal fun KeepOrDeleteSheet(
    title: String,
    text: String,
    keep: DataChoice,
    delete: DataChoice,
    onDismiss: () -> Unit,
) {
    AromaBottomSheet(onDismiss = onDismiss, title = title) { hideThen ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Space.s16)) {
            Text(
                text = text,
                style = AromaTheme.type.body,
                color = AromaTheme.colors.inkSecondary,
                modifier = Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s16),
            )
            listOf(keep, delete).forEach { choice ->
                SheetAction(
                    icon = choice.icon,
                    label = stringResource(choice.label),
                    onClick = {
                        hideThen {
                            choice.onChoose()
                            onDismiss()
                        }
                    },
                    destructive = choice == delete,
                )
                Text(
                    text = stringResource(choice.hint),
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.padding(start = PageMargin + Glyph.control + Space.s16, end = PageMargin, bottom = Space.s12),
                )
            }
        }
    }
}

@Composable
@ReadOnlyComposable
internal fun dateTime(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
