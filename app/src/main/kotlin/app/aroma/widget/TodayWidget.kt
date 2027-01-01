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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import app.aroma.R
import app.aroma.appContainer
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoRequest
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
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
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

internal data class TodayState(val plan: TodayPlan, val nextPhoto: Bitmap?, val thumbnails: Map<Photo, Bitmap?>) {
    private val drawn = HashMap<Any, Bitmap>()

    /** What looks the same in every size of the widget is drawn once, because the system counts each picture only once. */
    fun drawOnce(key: Any, draw: () -> Bitmap): Bitmap = drawn.getOrPut(key, draw)
}

/** The next planned meal and, given the room, the rest of the week. */
class TodayWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(TodayLayout.previewSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val states = context.todayStates()
        val first = states.first()
        provideThemedContent(context) {
            val state by states.collectAsState(first)
            TodayContent(state)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideThemedPreview(context) { TodayContent(previewToday(LocalContext.current)) }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in TodayRollover.actions) {
            onUpdate(context, AppWidgetManager.getInstance(context), TodayRollover.widgets(context))
        } else {
            super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        TodayRollover.schedule(context)
    }
}

/** Moves the Today widgets on as a meal ends, at midnight and as the clock or time zone changes, without waking the phone. */
internal object TodayRollover {
    private const val ROLL_OVER = "app.aroma.action.TODAY_ROLL_OVER"

    val actions = setOf(ROLL_OVER, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)

    fun widgets(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TodayWidgetReceiver::class.java))

    fun schedule(context: Context) {
        if (widgets(context).isEmpty()) return
        val rollOver = Intent(context, TodayWidgetReceiver::class.java).setAction(ROLL_OVER)
        val alarm = PendingIntent.getBroadcast(context, 0, rollOver, PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(AlarmManager::class.java).set(AlarmManager.RTC, nextChange(LocalDateTime.now()).millis(), alarm)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun Context.todayStates(): Flow<TodayState> =
    flow {
        while (true) {
            val now = LocalDateTime.now()
            emit(now)
            delay(nextChange(now).millis() - System.currentTimeMillis())
        }
    }.flatMapLatest { now -> appContainer.mealPlans.range(now.toLocalDate(), SHOWN_DAYS + 1).map { todayPlan(it, now) } }
        .distinctUntilChanged()
        .mapLatest { withPhotos(it) }

private fun LocalDateTime.millis(): Long = atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

private suspend fun Context.withPhotos(plan: TodayPlan): TodayState =
    coroutineScope {
        val next = plan.next?.recipe?.photo
        val nextPhoto = next?.let { async { load(it, PhotoSize.Full, NextPhotoSize) } }
        val thumbnails = plan.photos.associateWith { async { load(it, PhotoSize.Small, WidgetThumbnailSize) } }
        TodayState(plan, nextPhoto?.await(), thumbnails.mapValues { (_, photo) -> photo.await() })
    }

private suspend fun Context.load(photo: Photo, rendition: PhotoSize, size: Dp): Bitmap? =
    withTimeoutOrNull(PHOTO_PATIENCE) {
        val request =
            ImageRequest
                .Builder(this@load)
                .data(PhotoRequest(photo, rendition))
                .size((size.value * resources.displayMetrics.density).roundToInt())
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                // The app shows the same photos larger.
                .memoryCachePolicy(CachePolicy.READ_ONLY)
                .build()
        (SingletonImageLoader.get(this@load).execute(request) as? SuccessResult)?.image?.toBitmap()
    }

/** A photo that takes longer is left out, and the dish has a colour instead. */
private val PHOTO_PATIENCE = 5.seconds

/** As wide as the widget on most phones. */
private val NextPhotoSize = 360.dp
