package app.aroma.ui.components

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import app.aroma.core.format.NO_BREAK_SPACE
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun weekday(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)

/** For example "Mo", without the dot of an abbreviation. */
fun weekdayShort(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')

/** The name above the column of a day. "Wed" is wider than that when the letters are very large, "Mi" is not. */
@Composable
internal fun weekdayAbove(date: LocalDate, locale: Locale): String {
    val large = LocalDensity.current.fontScale >= 1.5f
    return remember(date, locale, large) {
        val name = weekdayShort(date, locale)
        if (large && name.length > 2) date.dayOfWeek.getDisplayName(TextStyle.NARROW_STANDALONE, locale) else name
    }
}

/** [parts], such as "EEEEMMMMd", stand in the order of the language. */
fun writtenDate(date: LocalDate, parts: String, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale))

/** For example "Donnerstag, 26. November". Where it breaks, the day stays beside its month. */
fun longDate(date: LocalDate, locale: Locale): String {
    val day = writtenDate(date, "MMMMd", locale)
    return writtenDate(date, "EEEEMMMMd", locale).replace(day, day.replace(' ', NO_BREAK_SPACE))
}
