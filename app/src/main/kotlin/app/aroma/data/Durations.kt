package app.aroma.data

import android.content.res.Resources
import app.aroma.R

/** "1 h 20 min" */
fun Resources.formatDuration(seconds: Int): String =
    listOf(
        R.string.duration_hours to seconds / 3600,
        R.string.duration_minutes to seconds / 60 % 60,
        R.string.duration_seconds to seconds % 60,
    ).filter { (_, amount) -> amount > 0 }
        .ifEmpty { listOf(R.string.duration_minutes to 0) }
        .joinToString(" ") { (unit, amount) -> getString(unit, amount) }
