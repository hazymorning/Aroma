package app.aroma.ui.components

import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** Full weekday name, e.g. "Monday". */
fun weekday(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)

/** Short standalone weekday name without a trailing period, e.g. "Mo". */
fun weekdayShort(date: LocalDate, locale: Locale): String = date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
