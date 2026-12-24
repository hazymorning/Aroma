package app.aroma.ui.components

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import app.aroma.R
import app.aroma.core.format.ReadTime
import app.aroma.core.format.TimeText
import app.aroma.core.model.RecipeTime
import app.aroma.data.formatDuration

private fun Resources.formatMinutes(minutes: Int): String = formatDuration(minutes * 60)

private fun Resources.formatReadTime(time: ReadTime): String {
    val upTo = time.upTo
    val written =
        when {
            upTo == null -> formatMinutes(time.minutes)
            upTo < 60 -> getString(R.string.duration_minutes_span, time.minutes, upTo)
            time.minutes % 60 == 0 && upTo % 60 == 0 -> getString(R.string.duration_hours_span, time.minutes / 60, upTo / 60)
            else -> formatMinutes(time.minutes) + "–" + formatMinutes(upTo)
        }
    return if (time.prefix.isEmpty()) written else "${time.prefix} $written"
}

/** A time Aroma cannot read shows as it was written. "0 min" is no time and shows nothing. */
@Composable
@ReadOnlyComposable
fun recipeTimeText(time: RecipeTime?): String? = LocalResources.current.recipeTimeText(time)

fun Resources.recipeTimeText(time: RecipeTime?): String? {
    if (time == null || time.isEmpty) return null
    time.minutes?.takeIf { it > 0 }?.let { return formatMinutes(it) }
    val text = time.text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val read = TimeText.read(text) ?: return text
    return if (read.minutes == 0 && read.upTo == null) null else formatReadTime(read)
}

fun formatClock(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0)
    val h = clamped / 3600
    val m = (clamped % 3600) / 60
    val s = clamped % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
