package app.aroma.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.size
import androidx.glance.layout.width
import app.aroma.AppContainer
import app.aroma.R
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.Clock
import java.time.LocalDateTime

internal sealed interface TodayState {
    data object Loading : TodayState

    /** [hero] is the lead meal's photo; [thumbnails] are keyed by recipe id. */
    data class Ready(val plan: TodayPlan, val hero: Bitmap?, val thumbnails: Map<String, Bitmap>) : TodayState
}

/** The next planned meal, the rest of its day and, given the room, the week. */
class TodayWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    /** The exact size, as the names are set to its width. */
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(TodayLayout.sizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.appContainer
        val clock = Clock.systemDefaultZone()
        val firstLook = container.widgetLooks.first()
        val firstState = todayStates(context, container, clock).firstShown(TodayState.Loading)
        TodayRollover.schedule(context, clock)
        provideContent {
            val look by container.widgetLooks.collectAsState(firstLook)
            val state by remember { todayStates(context, container, clock) }.collectAsState(firstState)
            WidgetTheme(look) { TodayContent(state) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val look = context.appContainer.widgetLooks.first()
        provideContent { WidgetTheme(look) { TodayContent(previewToday(LocalContext.current)) } }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in TodayRollover.actions) {
            val manager = AppWidgetManager.getInstance(context)
            onUpdate(context, manager, manager.getAppWidgetIds(ComponentName(context, javaClass)))
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        TodayRollover.cancel(context)
    }
}

/**
 * Redraws the Today widgets when a meal ends, at midnight and on clock or time zone changes.
 * The alarm is inexact and non-waking, so it never wakes the phone.
 */
internal object TodayRollover {
    private const val ROLL_OVER = "app.aroma.action.TODAY_ROLL_OVER"

    val actions = setOf(ROLL_OVER, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)

    fun schedule(context: Context, clock: Clock) {
        val at = clock.instant().plus(untilNextChange(LocalDateTime.now(clock), clock.zone))
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, at.toEpochMilli(), intent(context))
    }

    fun cancel(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(intent(context))

    private fun intent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TodayWidgetReceiver::class.java).setAction(ROLL_OVER),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}

/** Reads one day past [SHOWN_DAYS], for when the widget looks at tomorrow. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun todayStates(context: Context, container: AppContainer, clock: Clock): Flow<TodayState> =
    changesOfLead(clock)
        .flatMapLatest { now -> container.mealPlans.range(now.toLocalDate(), SHOWN_DAYS + 1L).map { todayPlan(it, now) } }
        .distinctUntilChanged()
        .mapLatest { plan -> context.withPhotos(plan) }

/** Emits now, then again at every [nextChange]. */
private fun changesOfLead(clock: Clock): Flow<LocalDateTime> =
    flow {
        while (true) {
            val now = LocalDateTime.now(clock)
            emit(now)
            delay(untilNextChange(now, clock.zone).toMillis())
        }
    }

private suspend fun Context.withPhotos(plan: TodayPlan): TodayState.Ready =
    coroutineScope {
        val hero =
            plan.next
                ?.recipe
                ?.photo
                ?.let { async { recipePhoto(it, HERO_SIZE) } }
        val thumbnails =
            plan.days
                .flatMap { it.meals }
                .mapNotNull { it.recipe }
                .distinctBy { it.id }
                .mapNotNull { recipe -> recipe.photo?.let { recipe.id to async { recipePhoto(it, THUMBNAIL_SIZE) } } }
        TodayState.Ready(plan, hero?.await(), thumbnails.mapNotNull { (id, photo) -> photo.await()?.let { id to it } }.toMap())
    }

/** Sharp enough for a three-cell cover and for the photo beside the name. */
private val HERO_SIZE = 200.dp
