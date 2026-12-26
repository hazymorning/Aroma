package app.aroma.widget

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetManager.Companion.SET_WIDGET_PREVIEWS_RESULT_SUCCESS
import androidx.glance.appwidget.updateAll
import app.aroma.BuildConfig
import app.aroma.appContainer
import app.aroma.core.model.MealPlanEntry
import app.aroma.data.attempt
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.time.Duration.Companion.seconds

internal object Widgets {
    /** Several items checked off in a row redraw the widget once. */
    private val SETTLE = 1.seconds

    suspend fun updateAll(context: Context) {
        TodayWidget().updateAll(context)
        ShoppingWidget().updateAll(context)
    }

    @OptIn(FlowPreview::class)
    fun follow(context: Context) {
        val container = context.appContainer

        fun redraw(changes: Flow<*>, update: suspend () -> Unit) =
            container.scope.launch { changes.debounce(SETTLE).collect { attempt { update() } } }

        val looks = context.widgetLooks().onEach { attempt { publishPreviews(context, it) } }
        redraw(looks.drop(1)) { updateAll(context) }

        val settings = container.settings.settings
        val openList = settings.map { it.lastShoppingList }.distinctUntilChanged()
        redraw(merge(openList.drop(1), container.shopping.changes())) { ShoppingWidget().updateAll(context) }

        // The day shown can be over at the start: a forced stop drops the alarm that would have moved the widget on.
        var drawn: Pair<LocalDate, List<MealPlanEntry>>? = null
        redraw(container.mealPlans.changes().onStart { emit(Unit) }) {
            val today = LocalDate.now()
            val plan = today to container.mealPlans.read(today, SHOWN_DAYS + 1)
            if (plan != drawn) TodayWidget().updateAll(context)
            drawn = plan
        }
        container.scope.launch { attempt { TodayRollover.schedule(context) } }
    }

    private suspend fun publishPreviews(context: Context, look: WidgetLook) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val drawn = "${BuildConfig.VERSION_CODE} $look"
        val record = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        if (record.getString(PREVIEWS, null) == drawn) return
        val manager = GlanceAppWidgetManager(context)
        val results = listOf(TodayWidgetReceiver::class, ShoppingWidgetReceiver::class).map { manager.setWidgetPreviews(it) }
        if (results.all { it == SET_WIDGET_PREVIEWS_RESULT_SUCCESS }) record.edit { putString(PREVIEWS, drawn) }
    }

    private const val PREVIEWS = "previews"
}
