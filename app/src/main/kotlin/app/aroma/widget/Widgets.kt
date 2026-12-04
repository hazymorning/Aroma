package app.aroma.widget

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetManager.Companion.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
import androidx.glance.appwidget.updateAll
import app.aroma.AppContainer
import app.aroma.BuildConfig
import app.aroma.data.attempt
import app.aroma.data.settings.inAppLanguage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the widgets current. They draw what the phone keeps; this draws them again for as long as the
 * app runs: both kinds when the app's look changes, the shopping widgets after a change to a list, and
 * the Today widgets after one to the plan, by the app or a widget. All of it on a best effort: what
 * fails waits for the next change and never reaches the app.
 */
internal object Widgets {
    /** Changes that come in a burst, like items checked one after another, draw the widgets once. */
    private val SETTLE = 1.seconds

    /** Draws every widget of both kinds again. */
    suspend fun updateAll(context: Context) {
        TodayWidget().updateAll(context)
        ShoppingWidget().updateAll(context)
    }

    fun follow(context: Context, container: AppContainer) {
        val look = container.widgetLooks.onEach { attempt { publishPreviews(context, it) } }.drop(1)
        val appList =
            container.settings.settings
                .map { it.lastShoppingList }
                .distinctUntilChanged()
                .drop(1)
        val lists = merge(appList, container.shopping.changes())
        container.scope.launch { look.settled().collect { attempt { updateAll(context) } } }
        container.scope.launch { lists.settled().collect { attempt { ShoppingWidget().updateAll(context) } } }
        container.scope.launch {
            container.mealPlans
                .changes()
                .settled()
                .collect { attempt { TodayWidget().updateAll(context) } }
        }
    }

    @OptIn(FlowPreview::class)
    private fun Flow<*>.settled(): Flow<*> = debounce(SETTLE)

    /**
     * From Android 15 on, the launcher's picker shows the widgets as the app draws them: in its
     * language and look. They are drawn again when either changes or the app is updated, as often
     * as the system allows.
     */
    private suspend fun publishPreviews(context: Context, look: WidgetLook) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val drawn = "${BuildConfig.VERSION_CODE} $look ${context.inAppLanguage().resources.configuration.locales.toLanguageTags()}"
        val record = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        if (record.getString(PREVIEWS, null) == drawn) return
        val manager = GlanceAppWidgetManager(context)
        val results = listOf(TodayWidgetReceiver::class, ShoppingWidgetReceiver::class).map { manager.setWidgetPreviews(it) }
        if (results.all { it == SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) record.edit { putString(PREVIEWS, drawn) }
    }

    private const val PREVIEWS = "previews"
}
