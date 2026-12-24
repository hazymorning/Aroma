package app.aroma.widget

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.unit.ColorProvider
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.glyph
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.todayMealLabel
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.DarkColors
import app.aroma.ui.theme.LightColors
import java.time.LocalDate
import kotlin.math.min

internal enum class TodayLayout {
    /** One cell. */
    Tile,

    /** A row in landscape. */
    Line,

    /** A row of two or three cells. */
    Banner,

    /** Two rows of two or three cells. */
    Cover,

    /** Four cells wide. */
    Tonight,

    /** From three rows on. */
    Week,
    ;

    companion object {
        private val PortraitRow = 90.dp
        private val CoverHeight = 170.dp

        val WeekBelow = 180.dp
        val LongRow = 440.dp

        val smallestSizes: Set<DpSize> =
            setOf(
                DpSize(WidgetSizes.Smallest, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Wide, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, PortraitRow),
                DpSize(WidgetSizes.Wide, PortraitRow),
                DpSize(LongRow, PortraitRow),
                DpSize(WidgetSizes.Narrow, CoverHeight),
                DpSize(WidgetSizes.Wide, WeekBelow),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Tall),
                DpSize(WidgetSizes.Wide, WidgetSizes.Tall),
            )

        fun at(size: DpSize): TodayLayout =
            when {
                size.width < WidgetSizes.Narrow -> Tile
                size.height < PortraitRow -> if (size.width < WidgetSizes.Wide) Tile else Line
                size.height >= WidgetSizes.Tall -> Week
                size.width >= WidgetSizes.Wide -> Tonight
                size.height >= CoverHeight -> Cover
                else -> Banner
            }
    }
}

@Composable
internal fun TodayContent(state: TodayState) {
    when (TodayLayout.at(LocalSize.current)) {
        TodayLayout.Tile -> Tile(state)
        TodayLayout.Line -> Line(state)
        TodayLayout.Banner -> Banner(state)
        TodayLayout.Cover -> Cover(state)
        TodayLayout.Tonight -> Tonight(state)
        TodayLayout.Week -> Week(state)
    }
}

/** What the widget leads with: the next meal, or the day itself when nothing is planned. */
private class Lead(
    val labels: List<String>,
    val name: String,
    val meal: MealPlanEntry?,
    val open: Action,
)

@Composable
@ReadOnlyComposable
private fun lead(plan: TodayPlan): Lead {
    val context = LocalContext.current
    val day = context.getString(if (plan.showsToday) R.string.home_today else R.string.home_tomorrow)
    val meal = plan.next ?: return Lead(listOf(day), context.getString(R.string.plan_nothing_planned), null, openPlan(plan.day.date))
    val kind = context.getString(meal.meal.labelRes())
    val labels =
        if (plan.showsToday) {
            listOf(context.resources.todayMealLabel(meal.meal), kind)
        } else {
            listOf(context.getString(R.string.widget_tomorrow_meal, kind), day)
        }
    return Lead(labels, meal.name, meal, open(meal))
}

@Composable
private fun Tile(state: TodayState) {
    val plan = state.plan
    val meal = plan.next
    if (meal == null) {
        val title = if (plan.showsToday) R.string.widget_today_empty else R.string.widget_tomorrow_empty
        WidgetMessage(R.drawable.ic_calendar_add, LocalContext.current.getString(title), openPlan(plan.day.date))
        return
    }
    WidgetSurface(
        GlanceModifier.clickable(open(meal)).semantics { contentDescription = meal.name },
        color = if (state.nextPhoto != null) GlanceTheme.colors.background else GlanceTheme.colors.surfaceVariant,
    ) {
        val frame = GlanceModifier.fillMaxSize()
        if (state.nextPhoto != null) Photo(state.nextPhoto, frame) else CentredGlyph(meal.glyph(), frame)
    }
}

@Composable
private fun Line(state: TodayState) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val side = min(WidgetThumbnailSize, size.height - LineInset * 2)
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(state.thumbnails[lead.meal?.recipe?.photo], glyphOf(lead.meal), side)
            Spacer(GlanceModifier.width(RowGap))
            Caption(
                lead,
                size.width - WidgetPadding * 2 - side - RowGap,
                Serif.CardTitle,
                lines = 1,
                labelled = size.height >= context.spToDp(META_LINE_HEIGHT) + LabelGap + context.linesHeight(Serif.CardTitle),
            )
        }
    }
}

@Composable
private fun Banner(state: TodayState) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val width = size.width - WidgetPadding * 2
    val room = size.height - WidgetPadding * 2 - context.spToDp(META_LINE_HEIGHT) - LabelGap
    val lines = (room / context.linesHeight(Serif.CardTitle)).toInt().coerceIn(1, 2)
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        if (state.nextPhoto != null) {
            Photo(state.nextPhoto, GlanceModifier.fillMaxSize())
            Column(GlanceModifier.fillMaxSize()) {
                Spacer(GlanceModifier.fillMaxWidth().defaultWeight().background(ImageProvider(R.drawable.widget_scrim_fade)))
                Box(
                    GlanceModifier
                        .fillMaxWidth()
                        .background(PhotoShade)
                        .padding(start = WidgetPadding, end = WidgetPadding, bottom = WidgetPadding),
                ) {
                    Caption(lead, width, Serif.CardTitle, lines, onPhoto = true)
                }
            }
        } else {
            Box(GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding), contentAlignment = Alignment.CenterStart) {
                Caption(lead, width, Serif.CardTitle, lines)
            }
        }
    }
}

@Composable
private fun Cover(state: TodayState) {
    val lead = lead(state.plan)
    val width = LocalSize.current.width - WidgetPadding * 2
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        Column(GlanceModifier.fillMaxSize()) {
            val frame = GlanceModifier.fillMaxWidth().defaultWeight()
            if (state.nextPhoto != null) {
                Photo(state.nextPhoto, frame)
            } else {
                CentredGlyph(glyphOf(lead.meal), frame.background(GlanceTheme.colors.surfaceVariant))
            }
            Box(GlanceModifier.fillMaxWidth().padding(WidgetPadding)) {
                Caption(lead, width, if (width >= SectionWidth) Serif.Section else Serif.CardTitle, lines = 2)
            }
        }
    }
}

@Composable
private fun Tonight(state: TodayState) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val inner = size.width - WidgetPadding * 2
    val beside = size.width >= TodayLayout.LongRow
    val below = !beside && size.height >= TodayLayout.WeekBelow
    val strip = context.spToDp(META_LINE_HEIGHT) + DayCircle + PlannedDot + StripGap * 2
    val top = size.height - WidgetPadding * 2 - if (below) strip + StripSpace else 0.dp
    val side = min(top, inner * PHOTO_SHARE)
    val stripWidth = if (beside) inner * STRIP_SHARE else 0.dp
    val words = inner - side - CaptionGap - if (beside) stripWidth + CaptionGap else 0.dp
    val label = context.spToDp(META_LINE_HEIGHT) + LabelGap
    val (serif, lines) = nameFit(words, top - label)
    val named = label + context.linesHeight(serif, context.serifLines(lead.name, serif, words, lines))
    val timed = top - named >= MetaGap + context.spToDp(META_LINE_HEIGHT)
    val recipe = lead.meal?.recipe
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(WidgetPadding)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(GlanceModifier.defaultWeight().clickable(lead.open)) {
                    val frame = GlanceModifier.size(side)
                    if (state.nextPhoto != null) {
                        Photo(state.nextPhoto, frame.cornerRadius(16.dp))
                    } else {
                        CentredGlyph(glyphOf(lead.meal), frame.fill(GlanceTheme.colors.surfaceVariant, R.drawable.widget_card))
                    }
                    Spacer(GlanceModifier.width(CaptionGap))
                    Caption(lead, words, serif, lines, time = if (timed) recipe?.let(context.resources::recipeTime) else null)
                }
                if (beside) {
                    Spacer(GlanceModifier.width(CaptionGap))
                    WeekStrip(state.plan, GlanceModifier.width(stripWidth))
                }
            }
            if (below) {
                Spacer(GlanceModifier.defaultWeight())
                WeekStrip(state.plan, GlanceModifier.fillMaxWidth())
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun nameFit(width: Dp, room: Dp): Pair<Serif, Int> {
    val context = LocalContext.current
    val large = (room / context.linesHeight(Serif.Section)).toInt()
    return if (width >= SectionWidth && large >= 2) {
        Serif.Section to min(large, NAME_LINES)
    } else {
        Serif.CardTitle to (room / context.linesHeight(Serif.CardTitle)).toInt().coerceIn(1, NAME_LINES)
    }
}

@Composable
private fun WeekStrip(plan: TodayPlan, modifier: GlanceModifier = GlanceModifier) {
    Row(modifier) {
        plan.days.forEach { StripDay(it, shown = it == plan.day, GlanceModifier.defaultWeight()) }
    }
}

@Composable
private fun StripDay(day: PlanDay, shown: Boolean, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val weekday = weekdayShort(day.date, context.locale)
    val planned = day.meals.isNotEmpty()
    val described =
        context.getString(if (planned) R.string.home_week_day_planned else R.string.home_week_day_free, weekday, day.date.dayOfMonth)
    Column(
        modifier.clickable(openPlan(day.date)).semantics { contentDescription = described },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(weekday, style = WidgetType.meta, maxLines = 1)
        Spacer(GlanceModifier.height(StripGap))
        val circle = GlanceModifier.size(DayCircle)
        Box(
            if (shown) circle.fill(colors.inverseSurface, R.drawable.widget_circle) else circle,
            contentAlignment = Alignment.Center,
        ) {
            SerifText(
                day.date.dayOfMonth.toString(),
                Serif.Figure,
                DayCircle,
                color = if (shown) colors.inverseOnSurface else colors.onSurface,
                tight = true,
            )
        }
        Spacer(GlanceModifier.height(StripGap))
        val dot = GlanceModifier.size(PlannedDot)
        Spacer(if (planned) dot.fill(colors.primary, R.drawable.widget_circle) else dot)
    }
}

@Composable
private fun Week(state: TodayState) {
    val context = LocalContext.current
    val plan = state.plan
    val planned = plan.days.count { it.meals.isNotEmpty() }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            WidgetHeader(
                title = context.getString(R.string.nav_meal_plan),
                subtitles = listOf(context.resources.getQuantityString(R.plurals.home_week_planned, planned, planned, plan.days.size)),
                onClick = openPlan(plan.day.date),
                modifier = GlanceModifier.padding(top = WidgetHeaderTop),
            )
            LazyColumn(GlanceModifier.defaultWeight().padding(horizontal = WidgetPadding)) {
                plan.days.forEachIndexed { index, day ->
                    if (index > 0) item { Spacer(GlanceModifier.height(RowSpace)) }
                    items(day.meals.ifEmpty { listOf(null) }) { DayRow(state, day, it) }
                }
                item { Spacer(GlanceModifier.height(WidgetPadding)) }
            }
        }
    }
}

/** A day without a dish offers to plan one. */
@Composable
private fun DayRow(state: TodayState, day: PlanDay, meal: MealPlanEntry?) {
    val context = LocalContext.current
    val colors = GlanceTheme.colors
    val size = LocalSize.current
    val wide = size.width >= WidgetSizes.Wide
    val dated = meal == day.meals.firstOrNull()
    val inner = size.width - WidgetPadding * 2
    val width = if (wide) inner - DateWidth - WidgetThumbnailSize - RowGap * 2 else inner
    val onClick = if (meal != null) open(meal) else openPlan(day.date)
    Row(GlanceModifier.fillMaxWidth().clickable(onClick).padding(vertical = RowSpace / 2)) {
        if (wide) {
            Column(GlanceModifier.width(DateWidth)) { if (dated) DateBeside(state.plan, day.date) }
            Spacer(GlanceModifier.width(RowGap))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (wide) {
                val glyph = if (meal != null) colors.onSurfaceVariant else colors.primary
                Thumbnail(state.thumbnails[meal?.recipe?.photo], meal?.glyph() ?: R.drawable.ic_add, WidgetThumbnailSize, glyph)
                Spacer(GlanceModifier.width(RowGap))
            }
            Column {
                if (!wide && dated) DateAbove(state.plan, day.date)
                if (meal != null) {
                    SerifText(meal.name, Serif.CardTitle, width, maxLines = 2)
                    MealMeta(state.plan, meal, width)
                } else {
                    Text(context.getString(R.string.plan_dish), style = WidgetType.label.copy(color = colors.primary), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun DateAbove(plan: TodayPlan, date: LocalDate) {
    Text(
        "${dayName(plan, date)} ${date.dayOfMonth}",
        style = if (date == plan.today) WidgetType.label.copy(color = GlanceTheme.colors.primary) else WidgetType.label,
        maxLines = 1,
        modifier = GlanceModifier.padding(bottom = 2.dp),
    )
}

@Composable
private fun DateBeside(plan: TodayPlan, date: LocalDate) {
    val colors = GlanceTheme.colors
    val today = date == plan.today
    Text(
        dayName(plan, date),
        style = if (today) WidgetType.meta.copy(color = colors.primary, fontWeight = FontWeight.Medium) else WidgetType.meta,
        maxLines = 1,
    )
    SerifText(
        date.dayOfMonth.toString(),
        Serif.Numeral,
        DateWidth,
        color = if (today) colors.onSurface else colors.onSurfaceVariant,
    )
}

/** "Dinner · 35 min"; the next meal says when it is instead, as in "Tonight · 35 min". */
@Composable
private fun MealMeta(plan: TodayPlan, meal: MealPlanEntry, width: Dp) {
    val context = LocalContext.current
    val next = meal == plan.next
    val recipe = meal.recipe
    val detail =
        if (recipe != null) context.resources.recipeTime(recipe) else meal.note.takeIf { it.isNotBlank() && meal.title.isNotBlank() }
    val labels = if (next) lead(plan).labels else listOf(context.getString(meal.meal.labelRes()))
    FittingText(
        labels.map { listOfNotNull(it, detail).joinToString(SEPARATOR) } + labels.last(),
        if (next) WidgetType.meta.copy(color = GlanceTheme.colors.primary) else WidgetType.meta,
        width,
    )
}

@Composable
private fun Caption(
    lead: Lead,
    width: Dp,
    serif: Serif,
    lines: Int,
    labelled: Boolean = true,
    time: String? = null,
    onPhoto: Boolean = false,
) {
    Column {
        if (labelled) {
            FittingText(lead.labels, if (onPhoto) WidgetType.meta.copy(color = LabelOnPhoto) else WidgetType.meta, width)
            Spacer(GlanceModifier.height(LabelGap))
        }
        SerifText(lead.name, serif, width, color = if (onPhoto) NameOnPhoto else GlanceTheme.colors.onSurface, maxLines = lines)
        if (time != null) {
            Spacer(GlanceModifier.height(MetaGap))
            Row(verticalAlignment = Alignment.CenterVertically) {
                WidgetGlyph(R.drawable.ic_clock, size = 16.dp)
                Spacer(GlanceModifier.width(4.dp))
                Text(time, style = WidgetType.meta, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Photo(bitmap: Bitmap, modifier: GlanceModifier = GlanceModifier) {
    Image(ImageProvider(bitmap), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
private fun Thumbnail(
    photo: Bitmap?,
    @DrawableRes glyph: Int,
    side: Dp,
    color: ColorProvider = GlanceTheme.colors.onSurfaceVariant,
) {
    val frame = GlanceModifier.size(side)
    if (photo != null) {
        Photo(photo, frame.cornerRadius(12.dp))
    } else {
        CentredGlyph(glyph, frame.fill(GlanceTheme.colors.surfaceVariant, R.drawable.widget_thumbnail), color, size = 20.dp)
    }
}

@DrawableRes
private fun glyphOf(meal: MealPlanEntry?): Int = meal?.glyph() ?: R.drawable.ic_calendar_add

@Composable
@ReadOnlyComposable
private fun open(meal: MealPlanEntry): Action {
    val recipe = meal.recipe ?: return openPlan(meal.date)
    return actionStartActivity(LaunchRequest.Recipe(recipe.id).intent(LocalContext.current))
}

@Composable
@ReadOnlyComposable
private fun openPlan(day: LocalDate): Action = actionStartActivity(LaunchRequest.MealPlan(day).intent(LocalContext.current))

@Composable
@ReadOnlyComposable
private fun dayName(plan: TodayPlan, date: LocalDate): String {
    val context = LocalContext.current
    return if (date == plan.today) context.getString(R.string.home_today) else weekdayShort(date, context.locale)
}

private val PhotoShade = Color(0x99000000)
private val NameOnPhoto = ColorProvider(LightColors.background)
private val LabelOnPhoto = ColorProvider(DarkColors.ink)

internal val WidgetThumbnailSize = 48.dp

private const val META_LINE_HEIGHT = 18f
private const val NAME_LINES = 3
private const val PHOTO_SHARE = 0.4f
private const val STRIP_SHARE = 0.42f

private val SectionWidth = 150.dp
private val LabelGap = 4.dp
private val MetaGap = 6.dp
private val CaptionGap = 16.dp
private val RowGap = 12.dp
private val RowSpace = 12.dp
private val LineInset = 8.dp
private val StripSpace = 12.dp
private val StripGap = 4.dp
private val DayCircle = 32.dp
private val PlannedDot = 4.dp
private val DateWidth = 44.dp
