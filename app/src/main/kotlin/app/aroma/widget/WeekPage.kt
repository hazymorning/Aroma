package app.aroma.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.weekdayShort

/** What comes next as a large photo, and below it or beside it the other dishes of the week. */
@Composable
internal fun WeekPage(state: TodayState) {
    val size = LocalSize.current
    val corner = LocalContext.current.innerCorner
    val isBeside = size.height < WidgetSizes.Tall
    val cover =
        if (isBeside) {
            DpSize(size.width * COVER_SHARE - PictureInset, size.height - PictureInset * 2)
        } else {
            val width = size.width - PictureInset * 2
            DpSize(width, minOf(width * COVER_RATIO, size.height * HIGHEST_COVER, LargestCover))
        }
    val shape = remember(size, isBeside) { dayShape(if (isBeside) size.width - cover.width - PictureInset else size.width) }
    val plan = state.plan
    val rows = remember(plan) { plan.rows() }
    val typesetter = rememberTypesetter()
    val style =
        remember(typesetter, rows, shape) {
            typesetter.styleForAll(
                rows.mapNotNull { it.meal?.name },
                typesetter.type.cardTitle,
                typesetter.type.cardTitleSmall,
                shape.room,
                2,
            )
        }
    WidgetSurface {
        Row(GlanceModifier.fillMaxSize()) {
            if (isBeside) {
                Box(GlanceModifier.padding(start = PictureInset, top = PictureInset)) { Cover(state, cover, corner) }
            }
            LazyColumn(GlanceModifier.fillMaxHeight().defaultWeight()) {
                item {
                    if (isBeside) {
                        Spacer(GlanceModifier.height(SmallInset))
                    } else {
                        Box(GlanceModifier.padding(PictureInset)) { Cover(state, cover, corner) }
                    }
                }
                items(rows) { DayRow(state, it, shape, style) }
                item { Spacer(GlanceModifier.height(SmallInset)) }
            }
        }
    }
}

/** A dish of a [day]. Without a [meal] the day is still free. */
private data class DayDish(val day: PlanDay, val meal: MealPlanEntry?, val isFirst: Boolean)

/** All but the dish on the photo. */
private fun TodayPlan.rows(): List<DayDish> =
    days.flatMap { day ->
        val others = day.meals.filter { it != next }
        when {
            others.isNotEmpty() -> others.mapIndexed { index, meal -> DayDish(day, meal, isFirst = index == 0) }
            day == this.day || day.meals.isNotEmpty() -> emptyList()
            else -> listOf(DayDish(day, meal = null, isFirst = true))
        }
    }

/** On a wide page the days stand in a column of their own. */
private class DayShape(val isDated: Boolean, val side: Dp, val room: Dp)

private fun dayShape(width: Dp): DayShape {
    val isDated = width >= WidgetSizes.Wide
    val side = if (isDated) WidgetThumbnailSize else SmallThumbnail
    return DayShape(isDated, side, width - WidgetPadding * 2 - side - PictureGap - if (isDated) DateWidth else 0.dp)
}

@Composable
private fun DayRow(state: TodayState, dish: DayDish, shape: DayShape, style: TextStyle) {
    val context = LocalContext.current
    val typesetter = rememberTypesetter()
    val colors = GlanceTheme.colors
    val (day, meal) = dish
    val isToday = day.date == state.plan.today
    val weekday = if (isToday) context.getString(R.string.home_today) else weekdayShort(day.date, context.locale)
    Row(
        GlanceModifier
            .fillMaxWidth()
            .clickable(if (meal != null) open(meal) else openPlan(day.date))
            .padding(start = WidgetPadding, end = WidgetPadding, top = if (dish.isFirst) DaySpace else RowSpace, bottom = RowSpace),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (shape.isDated) {
            Column(GlanceModifier.width(DateWidth)) {
                if (dish.isFirst) {
                    val number = context.getString(R.string.day_of_month, day.date.dayOfMonth)
                    WordsImage(remember(typesetter, weekday) { typesetter.set(weekday, typesetter.type.label, DateWidth) }, colors.ink)
                    WordsImage(
                        remember(typesetter, number) { typesetter.set(number, typesetter.type.meta, DateWidth) },
                        colors.inkSecondary,
                    )
                }
            }
        }
        if (meal != null) {
            val picture = Dish(meal.name, state.thumbnails[meal.recipe?.photo])
            DishImage(picture, DpSize(shape.side, shape.side), ThumbnailCorner, drawing = state::drawOnce)
        } else {
            PlusTile(shape.side)
        }
        Spacer(GlanceModifier.width(PictureGap))
        DishWords(meal, weekday.takeIf { !shape.isDated }, shape.room, style)
    }
}

/** The name, and below it "Abendessen · 35 Min.", with the [weekday] first where that has no column of its own. */
@Composable
private fun DishWords(meal: MealPlanEntry?, weekday: String?, width: Dp, style: TextStyle) {
    val context = LocalContext.current
    val typesetter = rememberTypesetter()
    val colors = GlanceTheme.colors
    val kind = meal?.let { context.getString(it.meal.labelRes()) }
    val recipe = meal?.recipe
    val detail =
        if (recipe != null) context.resources.recipeTime(recipe) else meal?.note?.takeIf { it.isNotBlank() && meal.title.isNotBlank() }
    val name =
        meal?.name?.let { name ->
            remember(typesetter, name, width, style) { typesetter.set(name, style, width, lines = 2) }
        }
    val below =
        remember(typesetter, kind, detail, weekday, width) {
            val parts = listOfNotNull(weekday, kind ?: context.getString(R.string.plan_free), detail)
            typesetter.label(parts.indices.reversed().map { parts.take(it + 1).joinToString(SEPARATOR) }, width, typesetter.type.meta)
        }
    Column {
        name?.let { WordsImage(it, colors.ink) }
        WordsImage(below, colors.inkSecondary)
    }
}

private const val COVER_SHARE = 0.5f
private const val COVER_RATIO = 0.62f
private const val HIGHEST_COVER = 0.52f
private val LargestCover = 260.dp

internal val WidgetThumbnailSize = 56.dp
private val SmallThumbnail = 44.dp
private val ThumbnailCorner = 14.dp
private val DateWidth = 54.dp
private val DaySpace = 8.dp
private val RowSpace = 4.dp
