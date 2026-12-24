package app.aroma.ui.components

import android.text.format.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun weekday(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)

/** For example "Mo", without the dot of an abbreviation. */
fun weekdayShort(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')

/** [parts], such as "EEEEMMMMd", stand in the order of the language. */
fun writtenDate(date: LocalDate, parts: String, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, parts), locale))

/** For example "Donnerstag, 26. November". */
fun longDate(date: LocalDate, locale: Locale): String = writtenDate(date, "EEEEMMMMd", locale)
