package app.aroma.ui.navigation

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import app.aroma.BuildConfig
import app.aroma.MainActivity
import app.aroma.R
import app.aroma.feature.editor.ImportInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.UUID

/** Why the app was opened or what it was asked to show: a share, a launcher or keyboard shortcut, a notification or a widget. */
sealed interface LaunchRequest {
    /** A shared link, imported right away. */
    data class Import(val url: String) : LaunchRequest

    /** Shared text or photos, reviewed on the add screen before import. */
    data class Shared(val text: String = "", val photos: List<Uri> = emptyList()) : LaunchRequest

    /** From an import notification or a meal tapped in a widget. */
    data class Recipe(val id: String) : LaunchRequest {
        fun intent(context: Context): Intent = Intent(OPEN_RECIPE, null, context, MainActivity::class.java).putExtra(EXTRA, id)
    }

    /** Shows an import, running or ended, from its notification. */
    data class ShowImport(val job: UUID) : LaunchRequest {
        fun intent(context: Context): Intent = Intent(SHOW_IMPORT, null, context, MainActivity::class.java).putExtra(EXTRA, job.toString())
    }

    /** From a failed backup's notification. */
    data object Backup : LaunchRequest {
        fun intent(context: Context): Intent = Intent(SHOW_BACKUP, null, context, MainActivity::class.java)
    }

    data object Search : LaunchRequest

    data object AddRecipe : LaunchRequest

    /** From the keyboard: one of the tabs, as it was left. */
    data class ShowTab(val tab: Tab) : LaunchRequest

    /** From a shortcut, or from a widget at [day]. */
    data class MealPlan(val day: LocalDate? = null) : LaunchRequest {
        fun intent(context: Context): Intent = Shortcut.MealPlan.intent(context).apply { day?.let { putExtra(EXTRA, it.toString()) } }
    }

    /** From a widget: [listId] is its list, and [add] focuses the add field. */
    data class Shopping(val listId: String? = null, val add: Boolean = false) : LaunchRequest {
        fun intent(context: Context): Intent =
            Shortcut.Shopping.intent(context).apply {
                listId?.let { putExtra(EXTRA, it) }
                if (add) putExtra(ADD, true)
            }
    }

    companion object {
        fun from(intent: Intent?): LaunchRequest? =
            when (intent?.action) {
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
                    Shortcut.entries.firstOrNull { it.action == intent?.action }?.request
                }
            }

        private const val OPEN_RECIPE = "app.aroma.action.OPEN_RECIPE"
        private const val SHOW_IMPORT = "app.aroma.action.SHOW_IMPORT"
        private const val SHOW_BACKUP = "app.aroma.action.SHOW_BACKUP"
        private const val EXTRA = "id"
        private const val ADD = "add"

        /**
         * A lone link is imported at once, on the phone; text and photos are reviewed first.
         * Only content URIs are taken, since a file URI could expose Aroma's own files.
         */
        private fun shared(intent: Intent, streams: List<Uri>): LaunchRequest? {
            // getStringExtra returns null for the styled text some apps share.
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

        /** Any app can send these actions, so a malformed id is ignored. */
        private fun importId(text: String?): UUID? =
            try {
                text?.let(UUID::fromString)
            } catch (_: IllegalArgumentException) {
                null
            }

        /** Likewise a malformed day, which opens the plan where it was. */
        private fun day(text: String?): LocalDate? =
            try {
                text?.let(LocalDate::parse)
            } catch (_: DateTimeParseException) {
                null
            }
    }
}

/** Launcher icon shortcuts. */
enum class Shortcut(
    val request: LaunchRequest,
    @StringRes private val label: Int,
    @StringRes private val longLabel: Int,
    @DrawableRes private val icon: Int,
) {
    Search(LaunchRequest.Search, R.string.shortcut_search, R.string.shortcut_search_long, R.drawable.shortcut_search),
    AddRecipe(LaunchRequest.AddRecipe, R.string.shortcut_add, R.string.shortcut_add_long, R.drawable.shortcut_add),
    MealPlan(LaunchRequest.MealPlan(), R.string.nav_meal_plan, R.string.shortcut_plan_long, R.drawable.shortcut_plan),
    Shopping(LaunchRequest.Shopping(), R.string.nav_shopping, R.string.shortcut_shopping_long, R.drawable.shortcut_shopping),
    ;

    val action = "app.aroma.action.${name.uppercase()}"

    fun intent(context: Context): Intent = Intent(action, null, context, MainActivity::class.java)

    companion object {
        /**
         * Launchers keep the labels until the next call, so this calls again once the version or the language differs
         * from the last success. Off the main thread, as it asks the system.
         */
        suspend fun publish(context: Context) {
            withContext(Dispatchers.IO) {
                val published = "${BuildConfig.VERSION_CODE} ${context.resources.configuration.locales.toLanguageTags()}"
                val record = context.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)
                if (record.getString(PUBLISHED, null) == published) return@withContext
                val shortcuts =
                    entries.map { shortcut ->
                        ShortcutInfoCompat
                            .Builder(context, shortcut.name)
                            .setShortLabel(context.getString(shortcut.label))
                            .setLongLabel(context.getString(shortcut.longLabel))
                            .setIcon(IconCompat.createWithResource(context, shortcut.icon))
                            .setIntent(shortcut.intent(context))
                            .build()
                    }
                if (ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)) record.edit { putString(PUBLISHED, published) }
            }
        }

        private const val PUBLISHED = "published"
    }
}
