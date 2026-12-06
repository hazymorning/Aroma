package app.aroma.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.core.model.MealPlanEntry
import app.aroma.data.attempt
import app.aroma.ui.components.labelRes
import app.aroma.ui.navigation.LaunchRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal sealed interface TodayState {
    data object Loading : TodayState

    /** [hero] is the lead meal's photo; [thumbnails] are keyed by recipe id. */
    data class Ready(val plan: TodayPlan, val hero: Bitmap?, val thumbnails: Map<String, Bitmap>) : TodayState
}

/** The next planned meal, the rest of its day and, given the room, the week. */
class TodayWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    override val sizeMode = SizeMode.Responsive(TodayLayout.sizes)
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

@Composable
internal fun TodayContent(state: TodayState) {
    val context = LocalContext.current
    val openPlan = actionStartActivity(LaunchRequest.MealPlan.intent(context))
    val layout = TodayLayout.at(LocalSize.current)
    when (state) {
        TodayState.Loading -> {
            // A tile shows only a photo, so it loads on the photo placeholder instead of text lines.
            if (layout == TodayLayout.Tile) WidgetSurface(color = WidgetColors.card) {} else WidgetSurface { LoadingOutline() }
        }

        is TodayState.Ready -> {
            val lead = state.plan.next
            when {
                layout == TodayLayout.Week -> Week(state, openPlan)
                lead == null -> EmptyDay(state.plan, layout, openPlan)
                layout == TodayLayout.Tile -> Tile(lead, state.hero)
                layout == TodayLayout.Banner -> Banner(state, lead)
                layout == TodayLayout.Line -> Line(state, lead)
                layout == TodayLayout.Cover -> Cover(state, lead)
                else -> HeroAndDay(state, lead)
            }
        }
    }
}

@Composable
private fun Tile(lead: MealPlanEntry, photo: Bitmap?) {
    val modifier = GlanceModifier.clickable(open(lead)).semantics { contentDescription = lead.name }
    if (photo != null) {
        WidgetSurface(modifier) { Photo(photo, GlanceModifier.fillMaxSize()) }
    } else {
        WidgetSurface(modifier, color = WidgetColors.card) {
            Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) { Glyph(lead.glyph, WidgetColors.onSurfaceVariant) }
        }
    }
}

/** The scrim keeps the words legible on any photo, even a white plate on a white table. */
@Composable
private fun Banner(state: TodayState.Ready, lead: MealPlanEntry) {
    val photo = state.hero
    WidgetSurface(GlanceModifier.clickable(open(lead))) {
        if (photo != null) {
            Photo(photo, GlanceModifier.fillMaxSize())
            Box(GlanceModifier.fillMaxSize().background(R.color.widget_scrim)) {}
        }
        BannerCaption(leadLabel(state.plan, lead), lead.name, onPhoto = photo != null)
    }
}

/** A landscape row fits one line of the name, a portrait row three. */
@Composable
private fun BannerCaption(label: String, name: String, onPhoto: Boolean = false) {
    Caption(
        label,
        name,
        GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding),
        onPhoto = onPhoto,
        nameLines = if (LocalSize.current.height < TodayLayout.PortraitRow) 1 else 3,
        verticalAlignment = Alignment.CenterVertically,
    )
}

@Composable
private fun Line(state: TodayState.Ready, lead: MealPlanEntry) {
    WidgetSurface(GlanceModifier.clickable(open(lead))) {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(lead, state.thumbnails[lead.recipe?.id])
            Spacer(GlanceModifier.width(16.dp))
            Caption(leadLabel(state.plan, lead), lead.name, GlanceModifier.defaultWeight(), nameLines = 1)
        }
    }
}

/** The scrim fades in above the caption and is solid behind it, so the words read on any photo. */
@Composable
private fun Cover(state: TodayState.Ready, lead: MealPlanEntry) {
    val photo = state.hero
    val label = leadLabel(state.plan, lead)
    WidgetSurface(GlanceModifier.clickable(open(lead))) {
        if (photo != null) {
            Photo(photo, GlanceModifier.fillMaxSize())
            Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.Bottom) {
                Box(GlanceModifier.fillMaxWidth().height(SCRIM_FADE).background(ImageProvider(R.drawable.widget_scrim_fade))) {}
                val scrim = GlanceModifier.fillMaxWidth().background(R.color.widget_scrim)
                Caption(
                    label,
                    lead.name,
                    scrim.padding(start = WidgetPadding, end = WidgetPadding, bottom = WidgetPadding),
                    onPhoto = true,
                    labelLines = 2,
                    nameLines = 3,
                )
            }
        } else {
            StandInOverWords(lead.glyph) { Caption(label, lead.name, labelLines = 2, nameLines = 3) }
        }
    }
}

/** Photo placeholder over [words], as the app's cards show a recipe without a photo. */
@Composable
private fun StandInOverWords(
    @DrawableRes glyph: Int,
    words: @Composable () -> Unit,
) {
    Column(GlanceModifier.fillMaxSize().padding(WidgetPadding)) {
        StandIn(glyph, GlanceModifier.fillMaxWidth().defaultWeight())
        Spacer(GlanceModifier.height(8.dp))
        words()
    }
}

/** Labels like "Tomorrow · Breakfast" outgrow two cells, so [labelLines] lets them wrap. */
@Composable
private fun Caption(
    label: String,
    name: String,
    modifier: GlanceModifier = GlanceModifier,
    onPhoto: Boolean = false,
    labelLines: Int = 1,
    nameLines: Int = 2,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
) {
    Column(modifier, verticalAlignment = verticalAlignment) {
        Text(
            label,
            style = if (onPhoto) WidgetType.small.copy(color = photoColor(R.color.widget_on_photo_variant)) else WidgetType.small,
            maxLines = labelLines,
        )
        Text(
            name,
            style = if (onPhoto) WidgetType.name.copy(color = photoColor(R.color.widget_on_photo)) else WidgetType.name,
            maxLines = nameLines,
        )
    }
}

/** Same in light and dark, as the photo behind does not change with the theme. */
@Composable
@ReadOnlyComposable
private fun photoColor(
    @ColorRes id: Int,
): ColorProvider = ColorProvider(Color(LocalContext.current.getColor(id)))

/** Lists the day from the lead meal on, so the lead is never scrolled away. */
@Composable
private fun HeroAndDay(state: TodayState.Ready, lead: MealPlanEntry) {
    val meals =
        state.plan.day.meals
            .dropWhile { it != lead }
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize().padding(WidgetPadding)) {
            // Clickable like the meal's row, so it needs the meal's name for screen readers too.
            val tile =
                GlanceModifier
                    .width(HERO_TILE_WIDTH)
                    .fillMaxHeight()
                    .clickable(open(lead))
                    .semantics { contentDescription = lead.name }
            PhotoTile(lead, state.hero, tile)
            Spacer(GlanceModifier.width(16.dp - MEAL_INSET))
            LazyColumn(GlanceModifier.defaultWeight().fillMaxHeight()) {
                items(meals) { meal -> MealRow(meal, label = if (meal == lead) leadLabel(state.plan, lead) else null) }
            }
        }
    }
}

@Composable
private fun Week(state: TodayState.Ready, openPlan: Action) {
    val context = LocalContext.current
    val photos = LocalSize.current.width >= WidgetSizes.Wide
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            WidgetHeader(context.getString(R.string.widget_meal_plan), openPlan, GlanceModifier.padding(top = HeaderTop))
            LazyColumn(GlanceModifier.defaultWeight().padding(horizontal = WidgetPadding - MEAL_INSET)) {
                state.plan.days.forEach { day ->
                    item { DayLabel(dayName(day.date, state.plan.today)) }
                    if (day.meals.isEmpty()) {
                        item { NothingPlanned(lead = day == state.plan.day, openPlan) }
                    } else {
                        items(day.meals) { meal ->
                            MealRow(meal, state.thumbnails[meal.recipe?.id], showPhoto = photos, washed = meal == state.plan.next)
                        }
                    }
                }
                item { Spacer(GlanceModifier.height(8.dp)) }
            }
        }
    }
}

/** Banner and cover have no room for a message with a button, so they caption the day like a meal. */
@Composable
private fun EmptyDay(plan: TodayPlan, layout: TodayLayout, openPlan: Action) {
    val context = LocalContext.current
    val today = plan.day.date == plan.today
    if (layout == TodayLayout.Banner || layout == TodayLayout.Cover) {
        val day = context.getString(if (today) R.string.widget_today else R.string.widget_tomorrow)
        val nothing = context.getString(R.string.widget_day_empty)
        WidgetSurface(GlanceModifier.clickable(openPlan)) {
            if (layout == TodayLayout.Cover) {
                StandInOverWords(R.drawable.ic_calendar_add) { Caption(day, nothing) }
            } else {
                BannerCaption(day, nothing)
            }
        }
    } else {
        WidgetMessage(
            icon = R.drawable.ic_calendar_add,
            title = context.getString(if (today) R.string.widget_today_empty else R.string.widget_tomorrow_empty),
            onClick = openPlan,
            button = context.getString(R.string.widget_plan_meal),
        )
    }
}

@Composable
private fun DayLabel(name: String) {
    Text(
        text = name,
        style = WidgetType.label.copy(color = WidgetColors.primary),
        maxLines = 1,
        modifier = GlanceModifier.fillMaxWidth().padding(start = MEAL_INSET, end = MEAL_INSET, top = 16.dp, bottom = 4.dp),
    )
}

/** [label] replaces the meal type; [washed] highlights the row with the sage wash. */
@Composable
private fun MealRow(
    meal: MealPlanEntry,
    photo: Bitmap? = null,
    showPhoto: Boolean = false,
    label: String? = null,
    washed: Boolean = false,
) {
    val context = LocalContext.current
    Row(
        modifier =
            GlanceModifier
                .fillMaxWidth()
                .then(if (washed) GlanceModifier.fill(WidgetColors.selected) else GlanceModifier)
                .clickable(open(meal))
                .padding(horizontal = MEAL_INSET, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPhoto) {
            Thumbnail(meal, photo)
            Spacer(GlanceModifier.width(16.dp))
        }
        Column(GlanceModifier.defaultWeight()) {
            val kind = label ?: context.getString(meal.type.labelRes)
            Text(
                kind,
                style = WidgetType.small.copy(color = if (washed) WidgetColors.onSelected else WidgetColors.onSurfaceVariant),
                maxLines = 1,
            )
            Text(
                meal.name,
                style = WidgetType.name.copy(color = if (washed) WidgetColors.onSelected else WidgetColors.onSurface),
                maxLines = 2,
            )
        }
    }
}

/** Only the [lead] day offers the link to plan a meal. */
@Composable
private fun NothingPlanned(lead: Boolean, openPlan: Action) {
    val context = LocalContext.current
    Row(
        GlanceModifier
            .fillMaxWidth()
            .height(TargetSize)
            .clickable(openPlan)
            .padding(horizontal = MEAL_INSET),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = context.getString(R.string.widget_day_empty),
            style = WidgetType.small,
            maxLines = 1,
            modifier = GlanceModifier.defaultWeight(),
        )
        if (lead) {
            Text(
                context.getString(R.string.widget_plan_meal),
                style = WidgetType.small.copy(color = WidgetColors.primary),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PhotoTile(meal: MealPlanEntry, photo: Bitmap?, modifier: GlanceModifier = GlanceModifier) {
    if (photo != null) Photo(photo, modifier.cornerRadius(CardCorner)) else StandIn(meal.glyph, modifier)
}

/** Placeholder for a missing photo. */
@Composable
private fun StandIn(
    @DrawableRes glyph: Int,
    modifier: GlanceModifier = GlanceModifier,
) {
    Box(modifier.fill(WidgetColors.card), contentAlignment = Alignment.Center) { Glyph(glyph, WidgetColors.onSurfaceVariant) }
}

@Composable
private fun Thumbnail(meal: MealPlanEntry, photo: Bitmap?) {
    if (photo != null) {
        Photo(photo, GlanceModifier.size(THUMBNAIL_SIZE).cornerRadius(ThumbnailCorner))
    } else {
        Box(GlanceModifier.size(THUMBNAIL_SIZE).fill(WidgetColors.card, R.drawable.widget_thumbnail), contentAlignment = Alignment.Center) {
            Glyph(meal.glyph, WidgetColors.onSurfaceVariant, size = 20.dp)
        }
    }
}

/** A meal with a recipe opens the recipe; a note opens the plan. */
@Composable
@ReadOnlyComposable
private fun open(meal: MealPlanEntry): Action {
    val context = LocalContext.current
    val intent = meal.recipe?.let { LaunchRequest.Recipe(it.id).intent(context) } ?: LaunchRequest.MealPlan.intent(context)
    return actionStartActivity(intent)
}

/** "Dinner", or "Tomorrow · Breakfast" once the widget looks at tomorrow. */
@Composable
@ReadOnlyComposable
private fun leadLabel(plan: TodayPlan, lead: MealPlanEntry): String {
    val context = LocalContext.current
    val kind = context.getString(lead.type.labelRes)
    return if (plan.day.date == plan.today) kind else context.getString(R.string.widget_tomorrow_meal, kind)
}

/** "Today", "Tomorrow", then the day of the week. */
@Composable
@ReadOnlyComposable
private fun dayName(date: LocalDate, today: LocalDate): String {
    val context = LocalContext.current
    return when (date) {
        today -> context.getString(R.string.widget_today)
        today.plusDays(1) -> context.getString(R.string.widget_tomorrow)
        else -> date.format(DateTimeFormatter.ofPattern("EEEE", context.resources.configuration.locales[0]))
    }
}

private val MealPlanEntry.name: String get() = recipe?.name ?: title.ifBlank { note }

@get:DrawableRes
private val MealPlanEntry.glyph: Int get() = if (recipe != null) R.drawable.ic_plate else R.drawable.ic_notes

/** Sharp enough for a 2x2 cover and for the photo beside the day. */
private val HERO_SIZE = 200.dp
private val HERO_TILE_WIDTH = 112.dp
private val THUMBNAIL_SIZE = 48.dp

/** Height of the scrim's fade above the caption. */
private val SCRIM_FADE = 48.dp

/** Room around the words for the sage wash. */
private val MEAL_INSET = 8.dp
