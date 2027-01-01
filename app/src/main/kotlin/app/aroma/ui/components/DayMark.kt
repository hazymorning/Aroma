package app.aroma.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate

/** A day at the edge of a page: "Di", and the date large below it. */
@Composable
internal fun DayMark(day: LocalDate, today: LocalDate, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val locale = currentLocale()
    val name = if (day == today) stringResource(R.string.home_today) else remember(day, locale) { weekdayShort(day, locale) }
    val spoken = remember(day, locale) { longDate(day, locale) }.let { if (day == today) stringResource(R.string.day_today, it) else it }
    Column(
        modifier.clearAndSetSemantics {
            contentDescription = spoken
            heading()
        },
    ) {
        Text(
            text = name,
            style = AromaTheme.type.meta.copy(fontWeight = FontWeight.Medium),
            color = if (day == today) colors.ink else colors.inkSecondary,
            softWrap = false,
            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true),
        )
        Text(day.dayOfMonth.toString(), AromaTheme.type.day, color = if (day < today) colors.inkTertiary else colors.ink)
    }
}
