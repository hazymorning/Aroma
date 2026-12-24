package app.aroma.data.sync.mealie

import android.content.res.Resources
import app.aroma.R
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.data.formatDuration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the sync writes into Mealie and into recipes, in the app's language. */
class SyncWords(private val resources: () -> Resources) {
    /** "1 h 20 min". Mealie gets a plain space where the app sets a narrow one. */
    fun duration(seconds: Int): String = resources().formatDuration(seconds).replace(NARROW_NO_BREAK_SPACE, ' ')

    /** "Mara made this", as Mealie's own button writes it. */
    fun madeThis(user: String): String = resources().getString(R.string.sync_made_this, user)

    /** The name for a version of [name] that is kept beside the other side's since [day]. */
    fun otherVersion(name: String, day: LocalDate): String {
        val here = resources()
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(here.configuration.locales[0])
        return here.getString(R.string.sync_other_version, name, date.format(day))
    }
}
