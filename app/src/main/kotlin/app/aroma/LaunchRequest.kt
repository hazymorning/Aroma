package app.aroma

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import app.aroma.core.format.ImportInput
import app.aroma.ui.navigation.Tab
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

sealed interface LaunchRequest {
    data class Import(val url: String) : LaunchRequest

    data class Shared(val text: String, val photos: List<Uri> = emptyList()) : LaunchRequest

    data class Recipe(val id: String) : LaunchRequest {
        fun intent(context: Context): Intent = Intent(OPEN_RECIPE, null, context, MainActivity::class.java).putExtra(EXTRA, id)
    }

    data class ShowImport(val job: UUID) : LaunchRequest {
        fun intent(context: Context): Intent = Intent(SHOW_IMPORT, null, context, MainActivity::class.java).putExtra(EXTRA, job.toString())
    }

    data object Backup : LaunchRequest {
        fun intent(context: Context): Intent = Intent(SHOW_BACKUP, null, context, MainActivity::class.java)
    }

    data object Search : LaunchRequest

    data object AllRecipes : LaunchRequest

    data object AddRecipe : LaunchRequest

    data class ShowTab(val tab: Tab) : LaunchRequest

    data class MealPlan(val day: LocalDate? = null) : LaunchRequest {
        fun intent(context: Context): Intent = Shortcut.MealPlan.intent(context).apply { day?.let { putExtra(EXTRA, it.toString()) } }
    }

    data class Shopping(val listId: String? = null, val add: Boolean = false) : LaunchRequest {
        fun intent(context: Context): Intent =
            Shortcut.Shopping.intent(context).apply {
                listId?.let { putExtra(EXTRA, it) }
                if (add) putExtra(ADD, true)
            }
    }

    companion object {
        fun from(intent: Intent): LaunchRequest? =
            when (intent.action) {
                Intent.ACTION_SEND -> {
                    shared(intent, listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)))
                }

                Intent.ACTION_SEND_MULTIPLE -> {
                    shared(intent, IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty())
                }

                OPEN_RECIPE -> {
                    intent.getStringExtra(EXTRA)?.let(::Recipe)
                }

                SHOW_IMPORT -> {
                    importId(intent.getStringExtra(EXTRA))?.let(::ShowImport)
                }

                SHOW_BACKUP -> {
                    Backup
                }

                Shortcut.MealPlan.action -> {
                    MealPlan(day(intent.getStringExtra(EXTRA)))
                }

                Shortcut.Shopping.action -> {
                    Shopping(intent.getStringExtra(EXTRA), intent.getBooleanExtra(ADD, false))
                }

                else -> {
                    Shortcut.entries.firstOrNull { it.action == intent.action }?.request
                }
            }

        private const val OPEN_RECIPE = "app.aroma.action.OPEN_RECIPE"
        private const val SHOW_IMPORT = "app.aroma.action.SHOW_IMPORT"
        private const val SHOW_BACKUP = "app.aroma.action.SHOW_BACKUP"
        private const val EXTRA = "id"
        private const val ADD = "add"

        /**
         * A link on its own is imported at once; text and photos are looked at first. A file link could lead to Aroma's
         * own files, so only content links count. A share opened again from the recent apps is not imported twice.
         */
        private fun shared(intent: Intent, streams: List<Uri>): LaunchRequest? {
            if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
            val text =
                intent
                    .getCharSequenceExtra(Intent.EXTRA_TEXT)
                    ?.toString()
                    .orEmpty()
                    .trim()
            val photos = streams.filter { it.scheme == ContentResolver.SCHEME_CONTENT && intent.type?.startsWith("image/") == true }
            val input = ImportInput.of(text)
            return when {
                photos.isNotEmpty() -> Shared(text, photos)
                input.link != null && input.text.isEmpty() -> Import(input.link)
                text.isNotEmpty() -> Shared(text)
                else -> null
            }
        }

        /** Any app can send these, so an id or a day that makes no sense is passed over. */
        private fun importId(text: String?): UUID? =
            try {
                text?.let(UUID::fromString)
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun day(text: String?): LocalDate? =
            try {
                text?.let(LocalDate::parse)
            } catch (_: DateTimeParseException) {
                null
            }
    }
}
