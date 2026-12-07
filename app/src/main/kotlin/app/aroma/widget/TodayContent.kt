package app.aroma.widget

import android.graphics.Bitmap
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.glance.GlanceModifier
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
import app.aroma.R
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.navigation.LaunchRequest
import java.time.LocalDate
import kotlin.math.min

/** The layout of [TodayLayout] for the widget's size. A meal opens its recipe; anything else opens the plan at its day. */
@Composable
internal fun TodayContent(state: TodayState) {
    val layout = TodayLayout.at(LocalSize.current)
    when (state) {
        TodayState.Loading -> {
            // A tile shows only a photo, so it loads on the photo placeholder instead of text lines.
            if (layout == TodayLayout.Tile) WidgetSurface(color = WidgetColors.card) {} else WidgetSurface { LoadingOutline() }
        }

        is TodayState.Ready -> {
            when (layout) {
                TodayLayout.Tile -> Tile(state)
                TodayLayout.Line -> Line(state)
                TodayLayout.Banner -> Banner(state)
                TodayLayout.Cover -> Cover(state)
                TodayLayout.Tonight -> Tonight(state)
                TodayLayout.Week -> Week(state)
            }
        }
    }
}

/**
 * What the widget leads with: the next meal, or its day when nothing is planned for it. [short] stands in for
 * [label] where that would be cut short, e.g. "Tomorrow" for "Tomorrow · Breakfast".
 */
private class Lead(
    val label: String,
    val short: String,
    val name: String,
    val meal: MealPlanEntry?,
    val open: Action,
)

@Composable
@ReadOnlyComposable
private fun lead(plan: TodayPlan): Lead {
    val context = LocalContext.current
    val meal = plan.next
    val today = plan.day.date == plan.today
    val day = context.getString(if (today) R.string.widget_today else R.string.widget_tomorrow)
    return when {
        meal == null -> {
            Lead(day, day, context.getString(R.string.widget_day_empty), meal = null, open = openPlan(plan.day.date))
        }

        today -> {
            Lead(todayLabel(meal.type), context.getString(meal.type.labelRes), meal.name, meal, open(meal))
        }

        else -> {
            Lead(
                context.getString(R.string.widget_tomorrow_meal, context.getString(meal.type.labelRes)),
                day,
                meal.name,
                meal,
                open(meal),
            )
        }
    }
}

/** As Home's Today box says it, e.g. "Tonight". */
@Composable
@ReadOnlyComposable
private fun todayLabel(type: MealType): String {
    val context = LocalContext.current
    return when (type) {
        MealType.Breakfast -> context.getString(R.string.home_today_breakfast)
        MealType.Lunch -> context.getString(R.string.home_today_lunch)
        MealType.Dinner -> context.getString(R.string.home_today_dinner)
        else -> context.getString(R.string.home_today_other, context.getString(type.labelRes))
    }
}

@Composable
private fun Tile(state: TodayState.Ready) {
    val meal = state.plan.next
    val photo = state.hero
    when {
        meal == null -> {
            val today = state.plan.day.date == state.plan.today
            WidgetMessage(
                icon = R.drawable.ic_calendar_add,
                title = LocalContext.current.getString(if (today) R.string.widget_today_empty else R.string.widget_tomorrow_empty),
                onClick = openPlan(state.plan.day.date),
            )
        }

        photo != null -> {
            WidgetSurface(GlanceModifier.clickable(open(meal)).semantics { contentDescription = meal.name }) {
                Photo(photo, GlanceModifier.fillMaxSize())
            }
        }

        else -> {
            WidgetSurface(GlanceModifier.clickable(open(meal)).semantics { contentDescription = meal.name }, color = WidgetColors.card) {
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) { Glyph(meal.glyph, WidgetColors.onSurfaceVariant) }
            }
        }
    }
}

/** A landscape row: the name beside a thumbnail, under its label where the row is high enough. */
@Composable
private fun Line(state: TodayState.Ready) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val side = min(THUMBNAIL_SIZE, size.height - LINE_INSET * 2)
    val labelled = size.height >= context.spHeight(EYEBROW_LINE) + EYEBROW_GAP + context.linesHeight(Serif.CardTitle)
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(lead.meal, state.thumbnails[lead.meal?.recipe?.id], side)
            Spacer(GlanceModifier.width(ROW_GAP))
            Caption(lead, size.width - WidgetPadding * 2 - side - ROW_GAP, Serif.CardTitle, lines = 1, labelled = labelled)
        }
    }
}

/**
 * The fade keeps the photo's top clear; the scrim below keeps the words legible on any photo, even a white plate.
 * The name takes a second line where one fits under the label.
 */
@Composable
private fun Banner(state: TodayState.Ready) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val photo = state.hero?.takeIf { lead.meal != null }
    val width = size.width - WidgetPadding * 2
    val room = size.height - WidgetPadding * 2 - context.spHeight(EYEBROW_LINE) - EYEBROW_GAP
    val lines = (room / context.linesHeight(Serif.CardTitle)).toInt().coerceIn(1, 2)
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        if (photo != null) {
            Photo(photo, GlanceModifier.fillMaxSize())
            Column(GlanceModifier.fillMaxSize()) {
                // Takes what the words leave, so they keep their size however low the banner.
                Box(GlanceModifier.fillMaxWidth().defaultWeight().background(ImageProvider(R.drawable.widget_scrim_fade))) {}
                Caption(
                    lead,
                    width,
                    Serif.CardTitle,
                    lines,
                    GlanceModifier
                        .fillMaxWidth()
                        .background(R.color.widget_scrim)
                        .padding(start = WidgetPadding, end = WidgetPadding, bottom = WidgetPadding),
                    onPhoto = true,
                )
            }
        } else {
            Caption(
                lead,
                width,
                Serif.CardTitle,
                lines,
                GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding),
                verticalAlignment = Alignment.CenterVertically,
            )
        }
    }
}

/** Home's Today box in small: the photo, then the name under its label. */
@Composable
private fun Cover(state: TodayState.Ready) {
    val lead = lead(state.plan)
    val width = LocalSize.current.width - WidgetPadding * 2
    WidgetSurface(GlanceModifier.clickable(lead.open)) {
        Column(GlanceModifier.fillMaxSize()) {
            Picture(lead, state.hero, GlanceModifier.fillMaxWidth().defaultWeight())
            Caption(
                lead,
                width,
                if (width >= SECTION_WIDTH) Serif.Section else Serif.CardTitle,
                lines = 2,
                GlanceModifier.fillMaxWidth().padding(WidgetPadding),
            )
        }
    }
}

/**
 * The photo beside the name, and the coming days as in Home's week where there is room: below it, or beside it in
 * a long landscape row.
 */
@Composable
private fun Tonight(state: TodayState.Ready) {
    val context = LocalContext.current
    val lead = lead(state.plan)
    val size = LocalSize.current
    val inner = size.width - WidgetPadding * 2
    val beside = size.width >= TodayLayout.LongRow
    val below = !beside && size.height >= TodayLayout.WeekBelow
    val strip = context.spHeight(META_LINE) + DAY_CIRCLE + PLANNED_DOT + STRIP_GAPS
    val top = size.height - WidgetPadding * 2 - if (below) strip + STRIP_SPACE else 0.dp
    val side = min(top, inner * PHOTO_SHARE)
    val stripWidth = if (beside) inner * STRIP_SHARE else 0.dp
    val words = inner - side - CAPTION_GAP - if (beside) stripWidth + CAPTION_GAP else 0.dp
    val labelled = context.spHeight(EYEBROW_LINE) + EYEBROW_GAP
    val (serif, lines) = nameFit(words, top - labelled)
    // The time, as in Home's Today box, where the name leaves a line for it.
    val named = labelled + context.linesHeight(serif, context.serifLines(lead.name, serif, words, lines))
    val time =
        lead.meal
            ?.recipe
            ?.let { context.resources.recipeTime(it) }
            ?.takeIf { top - named >= META_GAP + context.spHeight(META_LINE) }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize().padding(WidgetPadding)) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(GlanceModifier.defaultWeight().clickable(lead.open)) {
                    Picture(lead, state.hero, GlanceModifier.size(side), rounded = true)
                    Spacer(GlanceModifier.width(CAPTION_GAP))
                    Caption(lead, words, serif, lines, time = time)
                }
                if (beside) {
                    Spacer(GlanceModifier.width(CAPTION_GAP))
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

/** Set as large as Home's Today box sets it where two lines of that fit, else as card titles; up to three lines. */
@Composable
@ReadOnlyComposable
private fun nameFit(width: Dp, room: Dp): Pair<Serif, Int> {
    val context = LocalContext.current
    val large = (room / context.linesHeight(Serif.Section)).toInt()
    return if (width >= SECTION_WIDTH && large >= 2) {
        Serif.Section to min(large, NAME_LINES)
    } else {
        Serif.CardTitle to (room / context.linesHeight(Serif.CardTitle)).toInt().coerceIn(1, NAME_LINES)
    }
}

/** The shown day and the six after it, a dot under each with something planned, as Home's week. */
@Composable
private fun WeekStrip(plan: TodayPlan, modifier: GlanceModifier = GlanceModifier) {
    Row(modifier) {
        plan.days.forEach { day -> StripDay(day, shown = day == plan.day, GlanceModifier.defaultWeight()) }
    }
}

@Composable
private fun StripDay(day: PlanDay, shown: Boolean, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    val name = weekdayShort(day.date, context.resources.configuration.locales[0])
    val planned = day.meals.isNotEmpty()
    val described =
        context.getString(
            if (planned) R.string.home_week_day_planned else R.string.home_week_day_free,
            name,
            day.date.dayOfMonth,
        )
    Column(
        modifier.clickable(openPlan(day.date)).semantics { contentDescription = described },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = WidgetType.meta, maxLines = 1)
        Spacer(GlanceModifier.height(STRIP_GAPS / 2))
        val circle = if (shown) GlanceModifier.fill(WidgetColors.cta, R.drawable.widget_circle) else GlanceModifier
        Box(GlanceModifier.size(DAY_CIRCLE).then(circle), contentAlignment = Alignment.Center) {
            SerifText(
                day.date.dayOfMonth.toString(),
                Serif.Figure,
                DAY_CIRCLE,
                color = if (shown) WidgetColors.onCta else WidgetColors.onSurface,
                inked = true,
            )
        }
        Spacer(GlanceModifier.height(STRIP_GAPS / 2))
        val dot = if (planned) GlanceModifier.fill(WidgetColors.primary, R.drawable.widget_circle) else GlanceModifier
        Box(GlanceModifier.size(PLANNED_DOT).then(dot)) {}
    }
}

/** The coming days as the plan lists them: a date beside each day's dishes, or a way to plan one. */
@Composable
private fun Week(state: TodayState.Ready) {
    val context = LocalContext.current
    val plan = state.plan
    val wide = LocalSize.current.width >= WidgetSizes.Wide
    val planned = plan.days.count { it.meals.isNotEmpty() }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            WidgetHeader(
                title = context.getString(R.string.widget_meal_plan),
                onClick = openPlan(plan.day.date),
                modifier = GlanceModifier.padding(top = HeaderTop),
                subtitles = listOf(context.resources.getQuantityString(R.plurals.home_week_planned, planned, planned, plan.days.size)),
            )
            LazyColumn(GlanceModifier.defaultWeight().padding(horizontal = WidgetPadding)) {
                plan.days.forEachIndexed { index, day ->
                    if (index > 0) item { Spacer(GlanceModifier.height(DAY_SPACE)) }
                    if (day.meals.isEmpty()) {
                        item { OpenDay(plan, day, wide) }
                    } else {
                        items(day.meals) { meal ->
                            if (wide) PlanRow(plan, day, meal, state.thumbnails[meal.recipe?.id]) else NarrowPlanRow(plan, day, meal)
                        }
                    }
                }
                item { Spacer(GlanceModifier.height(WidgetPadding)) }
            }
        }
    }
}

/** As a row of the plan: the date by the day's first dish, then the dish's photo, name and meta. */
@Composable
private fun PlanRow(plan: TodayPlan, day: PlanDay, meal: MealPlanEntry, photo: Bitmap?) {
    val width = LocalSize.current.width - WidgetPadding * 2 - DATE_COLUMN - THUMBNAIL_SIZE - ROW_GAP * 2
    Row(GlanceModifier.fillMaxWidth().clickable(open(meal)).padding(vertical = ROW_SPACE / 2)) {
        DateColumn(plan, day.date, shown = meal == day.meals.first())
        Spacer(GlanceModifier.width(ROW_GAP))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(meal, photo, THUMBNAIL_SIZE)
            Spacer(GlanceModifier.width(ROW_GAP))
            Column {
                SerifText(meal.name, Serif.CardTitle, width, maxLines = 2)
                MealMeta(plan, meal, width)
            }
        }
    }
}

/** Two cells wide leaves no room for photos, and the name takes the date's place under a line naming the day. */
@Composable
private fun NarrowPlanRow(plan: TodayPlan, day: PlanDay, meal: MealPlanEntry) {
    Column(GlanceModifier.fillMaxWidth().clickable(open(meal)).padding(vertical = ROW_SPACE / 2)) {
        val width = LocalSize.current.width - WidgetPadding * 2
        if (meal == day.meals.first()) DayLine(plan, day.date)
        SerifText(meal.name, Serif.CardTitle, width, maxLines = 2)
        MealMeta(plan, meal, width)
    }
}

/** A day with nothing planned offers to plan a dish, in sage as the plan does. */
@Composable
private fun OpenDay(plan: TodayPlan, day: PlanDay, wide: Boolean) {
    val context = LocalContext.current
    val action = context.getString(R.string.plan_dish)
    if (wide) {
        Row(GlanceModifier.fillMaxWidth().clickable(openPlan(day.date)).padding(vertical = ROW_SPACE / 2)) {
            DateColumn(plan, day.date, shown = true)
            Spacer(GlanceModifier.width(ROW_GAP))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    GlanceModifier.size(THUMBNAIL_SIZE).fill(WidgetColors.card, R.drawable.widget_thumbnail),
                    contentAlignment = Alignment.Center,
                ) {
                    Glyph(R.drawable.ic_add, WidgetColors.primary, size = SMALL_GLYPH)
                }
                Spacer(GlanceModifier.width(ROW_GAP))
                Text(action, style = WidgetType.label.copy(color = WidgetColors.primary), maxLines = 1)
            }
        }
    } else {
        Column(GlanceModifier.fillMaxWidth().clickable(openPlan(day.date)).padding(vertical = ROW_SPACE / 2)) {
            DayLine(plan, day.date)
            Text(action, style = WidgetType.label.copy(color = WidgetColors.primary), maxLines = 1)
        }
    }
}

/** "Today" or the weekday over the day's number, as beside the plan: today in sage, the days after it quieter. */
@Composable
private fun DateColumn(plan: TodayPlan, date: LocalDate, shown: Boolean) {
    val today = date == plan.today
    Column(GlanceModifier.width(DATE_COLUMN)) {
        if (shown) {
            Text(
                dayName(date, plan.today),
                style = if (today) WidgetType.meta.copy(color = WidgetColors.primary, fontWeight = FontWeight.Medium) else WidgetType.meta,
                maxLines = 1,
            )
            SerifText(
                date.dayOfMonth.toString(),
                Serif.Numeral,
                DATE_COLUMN,
                color = if (today) WidgetColors.onSurface else WidgetColors.onSurfaceVariant,
            )
        }
    }
}

/** E.g. "Today 23" or "Tue 24", over a narrow week's dishes; today in sage. */
@Composable
private fun DayLine(plan: TodayPlan, date: LocalDate) {
    Text(
        "${dayName(date, plan.today)} ${date.dayOfMonth}",
        style = WidgetType.label.copy(color = if (date == plan.today) WidgetColors.primary else WidgetColors.onSurfaceVariant),
        maxLines = 1,
        modifier = GlanceModifier.padding(bottom = 2.dp),
    )
}

/**
 * "Dinner · 35 min", or a note's words when it has a title. The next meal says when it is, as the other layouts
 * label it, e.g. "Tonight · 35 min", in sage. Where the row is too narrow, the label shortens, then the detail goes.
 */
@Composable
private fun MealMeta(plan: TodayPlan, meal: MealPlanEntry, width: Dp) {
    val context = LocalContext.current
    val next = meal == plan.next
    val style = if (next) WidgetType.meta.copy(color = WidgetColors.primary) else WidgetType.meta
    val recipe = meal.recipe
    val detail =
        (if (recipe != null) context.resources.recipeTime(recipe) else meal.note.takeIf { meal.title.isNotBlank() })
            ?.takeIf { it.isNotBlank() }
    val kinds = if (next) lead(plan).let { listOf(it.label, it.short) } else listOf(context.getString(meal.type.labelRes))
    val lines = kinds.map { listOfNotNull(it, detail).joinToString(SEPARATOR) } + kinds.last()
    Text(lines.firstOrNull { context.fitsLine(it, style, width) } ?: lines.last(), style = style, maxLines = 1)
}

/**
 * The lead's name under its label, unless [labelled] is false where the height has no room for both, and over its
 * [time] where given.
 */
@Composable
private fun Caption(
    lead: Lead,
    width: Dp,
    serif: Serif,
    lines: Int,
    modifier: GlanceModifier = GlanceModifier,
    onPhoto: Boolean = false,
    labelled: Boolean = true,
    time: String? = null,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
) {
    val context = LocalContext.current
    Column(modifier, verticalAlignment = verticalAlignment) {
        if (labelled) {
            val label = if (context.fitsLine(lead.label, WidgetType.label, width)) lead.label else lead.short
            val color = if (onPhoto) photoColor(R.color.widget_on_photo_variant) else WidgetColors.onSurfaceVariant
            Text(label, style = WidgetType.label.copy(color = color), maxLines = 1)
            Spacer(GlanceModifier.height(EYEBROW_GAP))
        }
        SerifText(
            lead.name,
            serif,
            width,
            color = if (onPhoto) photoColor(R.color.widget_on_photo) else WidgetColors.onSurface,
            maxLines = lines,
        )
        if (time != null) {
            Spacer(GlanceModifier.height(META_GAP))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_clock, WidgetColors.onSurfaceVariant, size = META_GLYPH)
                Spacer(GlanceModifier.width(4.dp))
                Text(time, style = WidgetType.meta, maxLines = 1)
            }
        }
    }
}

/** Same in light and dark, as the photo behind does not change with the theme. */
@Composable
@ReadOnlyComposable
private fun photoColor(
    @ColorRes id: Int,
): ColorProvider = ColorProvider(Color(LocalContext.current.getColor(id)))

/**
 * The lead's photo, else a stand-in as the app's cards show one: the meal's glyph, or the plan's when nothing is
 * planned. [rounded] gives it the cards' corners; otherwise it runs to the widget's edges.
 */
@Composable
private fun Picture(lead: Lead, photo: Bitmap?, modifier: GlanceModifier = GlanceModifier, rounded: Boolean = false) {
    val shown = photo?.takeIf { lead.meal != null }
    if (shown != null) {
        Photo(shown, if (rounded) modifier.cornerRadius(CardCorner) else modifier)
    } else {
        Box(
            if (rounded) modifier.fill(WidgetColors.card) else modifier.background(WidgetColors.card),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(lead.meal?.glyph ?: R.drawable.ic_calendar_add, WidgetColors.onSurfaceVariant)
        }
    }
}

/** [meal]'s photo, or its glyph on the photo's stand-in; with no meal, the plan's glyph. */
@Composable
private fun Thumbnail(meal: MealPlanEntry?, photo: Bitmap?, side: Dp) {
    if (photo != null) {
        Photo(photo, GlanceModifier.size(side).cornerRadius(ThumbnailCorner))
    } else {
        Box(GlanceModifier.size(side).fill(WidgetColors.card, R.drawable.widget_thumbnail), contentAlignment = Alignment.Center) {
            Glyph(meal?.glyph ?: R.drawable.ic_calendar_add, WidgetColors.onSurfaceVariant, size = SMALL_GLYPH)
        }
    }
}

/** A meal with a recipe opens the recipe; a note opens the plan at its day. */
@Composable
@ReadOnlyComposable
private fun open(meal: MealPlanEntry): Action {
    val context = LocalContext.current
    val recipe = meal.recipe ?: return openPlan(meal.date)
    return actionStartActivity(LaunchRequest.Recipe(recipe.id).intent(context))
}

@Composable
@ReadOnlyComposable
private fun openPlan(day: LocalDate): Action = actionStartActivity(LaunchRequest.MealPlan(day).intent(LocalContext.current))

/** "Today", then the short weekday, as beside the plan. */
@Composable
@ReadOnlyComposable
private fun dayName(date: LocalDate, today: LocalDate): String {
    val context = LocalContext.current
    return if (date == today) context.getString(R.string.widget_today) else weekdayShort(date, context.resources.configuration.locales[0])
}

private val MealPlanEntry.name: String get() = recipe?.name ?: title.ifBlank { note }

@get:DrawableRes
private val MealPlanEntry.glyph: Int get() = if (recipe != null) R.drawable.ic_plate else R.drawable.ic_notes

/** Photos the widget shows beside a name, as in the plan. */
internal val THUMBNAIL_SIZE = 48.dp

/** Between a label and the name under it. */
private val EYEBROW_GAP = 4.dp

/** A label's line at 14 sp in the system's sans, in sp so it grows with the reader's text size. */
private const val EYEBROW_LINE = 20f

/** A weekday's or a time's line at 13 sp. */
private const val META_LINE = 18f

/** Between a name and its time. */
private val META_GAP = 6.dp

private val META_GLYPH = 16.dp

/** Between a photo and its words. */
private val CAPTION_GAP = 16.dp

/** Between a thumbnail and its words, and between a date and its row. */
private val ROW_GAP = 12.dp

/** Between rows of the week. */
private val ROW_SPACE = 12.dp

/** Added between the week's days, so they stand twice as far apart as its rows, as on the plan. */
private val DAY_SPACE = ROW_SPACE

/** Room above and below a landscape row's thumbnail. */
private val LINE_INSET = 8.dp

/** Names get Home's large serif from this width of words, where its two lines hold most names. */
private val SECTION_WIDTH = 150.dp

private const val NAME_LINES = 3

/** Of the width inside the padding, the photo beside the name takes at most this share. */
private const val PHOTO_SHARE = 0.4f

/** Of the width inside the padding, a strip beside the name takes this share. */
private const val STRIP_SHARE = 0.42f

/** Between the photo and the week under it. */
private val STRIP_SPACE = 12.dp

private val DAY_CIRCLE = 32.dp
private val PLANNED_DOT = 4.dp

/** Above and below a day's circle. */
private val STRIP_GAPS = 8.dp

/** Wide enough for "Today" and two digits beside the plan's rows. */
private val DATE_COLUMN = 44.dp

private val SMALL_GLYPH = 20.dp
