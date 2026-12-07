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
import java.time.Clock
import kotlin.time.Duration.Companion.seconds

/**
 * Redraws the widgets on look, list and plan changes while the app runs.
 * Best effort: a failed update waits for the next change and never reaches the app.
 */
internal object Widgets {
    /** Debounce, so a burst of changes such as several checks in a row redraws once. */
    private val SETTLE = 1.seconds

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
        // The days the Today widgets show, as most writes to recipes leave them as they are.
        container.scope.launch {
            todayPlans(container, Clock.systemDefaultZone())
                .drop(1)
                .settled()
                .collect { attempt { TodayWidget().updateAll(context) } }
        }
    }

    @OptIn(FlowPreview::class)
    private fun Flow<*>.settled(): Flow<*> = debounce(SETTLE)

    /**
     * Publishes picker previews in the app's language and look (Android 15+). The system rate-limits this,
     * so it reruns only once version, look or language differ from the last success.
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
