package app.aroma

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Shortcut(
    val request: LaunchRequest,
    @StringRes private val label: Int,
    @StringRes private val longLabel: Int,
    @DrawableRes private val icon: Int,
) {
    Search(LaunchRequest.Search, R.string.shortcut_search, R.string.search_recipes_hint, R.drawable.shortcut_search),
    AddRecipe(LaunchRequest.AddRecipe, R.string.editor_title_new, R.string.shortcut_add_long, R.drawable.shortcut_add),
    MealPlan(LaunchRequest.MealPlan(), R.string.nav_meal_plan, R.string.shortcut_plan_long, R.drawable.shortcut_plan),
    Shopping(LaunchRequest.Shopping(), R.string.nav_shopping, R.string.shortcut_shopping_long, R.drawable.shortcut_shopping),
    ;

    val action = "app.aroma.action.${name.uppercase()}"

    fun intent(context: Context): Intent = Intent(action, null, context, MainActivity::class.java)

    companion object {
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
