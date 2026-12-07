package app.aroma.feature.settings

import android.text.format.DateUtils
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import java.time.Instant

/** A group's head over its box of rows; the [first] group of a page has no room above it. */
@Composable
internal fun Group(title: String, first: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    GroupHead(title, Modifier.padding(top = if (first) 0.dp else SectionGap, bottom = Space.s12))
    TonalBox(contentPadding = PaddingValues(), content = content)
}

/** A note under a box. */
@Composable
internal fun Note(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        modifier = Modifier.padding(top = Space.s12, start = Space.s4, end = Space.s4),
    )
}

/** What the sheet action above it does, set under its label. */
@Composable
internal fun Hint(text: String) {
    Text(
        text = text,
        style = AromaTheme.type.bodySmall,
        modifier = Modifier.padding(start = PageMargin + SheetActionText, end = PageMargin, bottom = Space.s12),
    )
}

/** Label inset of a sheet action: its glyph plus the gap. */
private val SheetActionText = Glyph.control + Space.s16

@Composable
internal fun dateTime(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
