package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.Card
import app.aroma.ui.components.DayMark
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.longDate
import app.aroma.ui.components.onStartMargin
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.pressTintAround
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.surface
import app.aroma.ui.components.weekday
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate
import kotlin.time.Duration.Companion.days

internal sealed interface AgendaLine {
    val key: String

    /** Days of this week that are over, on one line until they are opened. */
    data class Past(val days: List<MealPlanDay>) : AgendaLine {
        override val key get() = "past"
    }

    data class Day(val day: MealPlanDay) : AgendaLine {
        override val key get() = "day-${day.date}"
    }
}

/** A day of this week that is over stays only if something was planned: there is nothing else to look back on. */
internal fun MealPlanUiState.agendaLines(pastOpen: Boolean): List<AgendaLine> {
    val (over, toCome) = if (showsToday) days.partition { it.date < today } else emptyList<MealPlanDay>() to days
    val past = over.filter { it.entries.isNotEmpty() }
    val folded = past.size >= FOLD_FROM && !pastOpen
    val lines = (if (folded) toCome else past + toCome).map(AgendaLine::Day)
    return if (folded) listOf(AgendaLine.Past(past)) + lines else lines
}

private const val FOLD_FROM = 2

internal fun LazyListScope.agenda(state: MealPlanUiState, actions: MealPlanActions, stacked: Boolean) {
    if (state.isLoading) {
        item(key = "loading") { AgendaSkeleton(LOADING_DAYS, Modifier.skeletonRow(this).fillMaxWidth()) }
        return
    }
    val lines = state.agendaLines(state.pastOpen)
    items(lines, key = { it.key }, contentType = { it::class }) { line ->
        val modifier = Modifier.animateOpenRow(this).clearOfBars()
        when (line) {
            is AgendaLine.Past -> PastDays(line.days, actions.onOpenPast, modifier.fillMaxWidth())
            is AgendaLine.Day -> AgendaDay(line.day, state.today, actions, stacked, first = line == lines.first(), modifier)
        }
    }
    if (state.hasWeekEnd) {
        item(key = "end") { WeekEnd(state, actions, Modifier.animateRow(this).clearOfBars().padding(top = Space.s20)) }
    }
}

/** Beside the day there has to be room for the name of a dish. Where there is none, the day stands above it. */
@Composable
@ReadOnlyComposable
internal fun standsAbove(width: Dp): Boolean {
    val fontScale = LocalDensity.current.fontScale
    val name = width - PageMargin * 2 - DateColumn - DateGap - ThumbnailSize - Space.s16
    return fontScale > LARGE_FONT || name < NameRoom * fontScale
}

private const val LARGE_FONT = 1.16f
private val NameRoom = 150.dp

/** Today has large photos. The other days stand beside their dates. The [first] one begins where its column does. */
@Composable
internal fun AgendaDay(
    day: MealPlanDay,
    today: LocalDate,
    actions: MealPlanActions,
    stacked: Boolean,
    first: Boolean,
    modifier: Modifier = Modifier,
) {
    val apart = modifier.fillMaxWidth().padding(top = if (first) 0.dp else DayGap / 2, bottom = DayGap / 2)
    val place = apart.padding(horizontal = PageMargin)
    when {
        day.date == today -> {
            TodayDishes(day, today, actions, apart.padding(horizontal = BarMargin))
        }

        stacked -> {
            Column(place) {
                val locale = currentLocale()
                val name = remember(day.date, locale) { longDate(day.date, locale) }
                GroupHead(name, Modifier.padding(bottom = Space.s8))
                Dishes(day, today, actions)
            }
        }

        else -> {
            Row(place, horizontalArrangement = Arrangement.spacedBy(DateGap)) {
                if (day.entries.isEmpty()) {
                    DayMark(day.date, today, Modifier.width(DateColumn).heightIn(min = FreeHeight).wrapContentHeight())
                } else {
                    // What can be tapped around the plus reaches into the gap below, so that one dish takes no more room than its photo.
                    Column(Modifier.width(DateColumn).height(ThumbnailSize).wrapContentHeight(Alignment.Top, unbounded = true)) {
                        DayMark(day.date, today)
                        if (day.date >= today) AnotherDish(day.date, onAdd = { actions.onAdd(day.date) })
                    }
                }
                Dishes(day, today, actions, Modifier.weight(1f))
            }
        }
    }
}

/** Also for the only dish of a day, which is still seen while it leaves. */
private fun MealPlanDay.beginsWith(entry: MealPlanEntry): Boolean = entries.isEmpty() || entries.first() == entry

@Composable
private fun TodayDishes(day: MealPlanDay, today: LocalDate, actions: MealPlanActions, modifier: Modifier = Modifier) {
    Column(modifier) {
        val height = if (day.entries.size > 1 || LocalWindowLayout.current.shortHeight) TodayLow else TodayHigh
        RowsInMotion(day.entries, key = { it.id }) { entry ->
            val first = day.beginsWith(entry)
            TodayDish(entry, today, actions, height, Modifier.padding(top = if (first) 0.dp else DishGap), adds = first)
        }
        AnimatedVisibility(day.entries.isEmpty(), enter = RoomOpens, exit = RoomCloses) {
            FreeToday(onAdd = { actions.onAdd(day.date) })
        }
    }
}

@Composable
private fun Dishes(day: MealPlanDay, today: LocalDate, actions: MealPlanActions, modifier: Modifier = Modifier) {
    Column(modifier) {
        RowsInMotion(day.entries, key = { it.id }) { entry ->
            val first = day.beginsWith(entry)
            PlannedDish(entry, today, actions, Modifier.padding(top = if (first) 0.dp else DishGap))
        }
        AnimatedVisibility(day.entries.isEmpty(), enter = RoomOpens, exit = RoomCloses) {
            if (day.date < today) {
                Box(Modifier.heightIn(min = FreeHeight), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(R.string.plan_nothing_planned), style = AromaTheme.type.bodySmall)
                }
            } else {
                FreeDay(day.date, onAdd = { actions.onAdd(day.date) })
            }
        }
    }
}

/** Below the date of a day that has a dish already. */
@Composable
private fun AnotherDish(date: LocalDate, onAdd: () -> Unit) {
    val label = addLabel(date)
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .size(DateColumn, PlusHeight)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onAdd)
            .semantics { contentDescription = label }
            .pressTintAround(interaction, CircleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        DecorativeIcon(
            R.drawable.ic_add,
            AromaTheme.colors.inkTertiary,
            Modifier.onStartMargin(R.drawable.ic_add, Glyph.meta),
            Glyph.meta,
        )
    }
}

@Composable
private fun FreeDay(date: LocalDate, onAdd: () -> Unit) {
    val label = addLabel(date)
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(interaction)
            .surface(AromaTheme.shapes.thumbnail)
            .clickable(interactionSource = interaction, indication = PressTint, role = Role.Button, onClick = onAdd)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .heightIn(min = FreeHeight)
            .padding(horizontal = Space.s20, vertical = Space.s8),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DecorativeIcon(R.drawable.ic_add, colors.inkSecondary)
        Text(stringResource(R.string.plan_free), AromaTheme.type.label, color = colors.inkSecondary)
    }
}

/** Today asks for a dish on a card of its own. */
@Composable
private fun FreeToday(onAdd: () -> Unit) {
    Card(Modifier.fillMaxWidth(), onClick = onAdd, shape = AromaTheme.shapes.large) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = Space.s16)) {
                Text(stringResource(R.string.home_today), AromaTheme.type.eyebrow)
                Text(stringResource(R.string.plan_today_free), AromaTheme.type.section, Modifier.padding(top = 2.dp))
            }
            Box(Modifier.size(TouchTarget).background(AromaTheme.colors.button, CircleShape), contentAlignment = Alignment.Center) {
                DecorativeIcon(R.drawable.ic_add, AromaTheme.colors.onButton)
            }
        }
    }
}

private val DateColumn = 42.dp
private val DateGap = Space.s16
private val DayGap = 28.dp
private val DishGap = Space.s12
private val FreeHeight = 60.dp
private val PlusHeight = 34.dp
private val TodayHigh = 226.dp
private val TodayLow = 164.dp

/** For example "Mo–Mi · 2 Gerichte". */
@Composable
private fun PastDays(days: List<MealPlanDay>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val dishes = days.sumOf { it.entries.size }
    val span = "${weekdayShort(days.first().date, locale)}–${weekdayShort(days.last().date, locale)}"
    val count = pluralStringResource(R.plurals.plan_week_dishes, dishes, dishes)
    val ink = AromaTheme.colors.inkSecondary
    Row(
        modifier
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.plan_show_past), onClick = onOpen)
            .heightIn(min = TouchTarget)
            .padding(horizontal = PageMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(span + SEPARATOR + count, AromaTheme.type.label, Modifier.weight(1f), ink)
        DecorativeIcon(R.drawable.ic_expand_more, ink)
    }
}

/** "Zutaten für Mi bis So": what is cooked from today on. */
@Composable
@ReadOnlyComposable
internal fun ingredientsTitle(state: MealPlanUiState): String {
    val locale = currentLocale()
    val first = state.cookingDays.first().date
    val last = state.cookingDays.last().date
    return when (last) {
        state.today -> stringResource(R.string.plan_ingredients_today)
        first -> stringResource(R.string.plan_ingredients_day, weekday(first, locale))
        else -> stringResource(R.string.plan_ingredients_days, weekdayShort(first, locale), weekdayShort(last, locale))
    }
}

/** Whether there is something to buy for the week, or nothing planned yet that could be bought for. */
internal val MealPlanUiState.hasWeekEnd: Boolean get() = isFree || (cookingDays.isNotEmpty() && toBuy.isNotEmpty())

/** Everything there is to cook, bought in one go. An empty week says that this is what it is for. */
@Composable
internal fun WeekEnd(state: MealPlanUiState, actions: MealPlanActions, modifier: Modifier = Modifier) {
    if (state.isFree) {
        SmallNote(stringResource(R.string.plan_what_for), modifier)
        return
    }
    Card(modifier.fillMaxWidth().padding(horizontal = BarMargin)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.s16),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Ingredients(state, Modifier.padding(end = Space.s16))
            ToList(state, actions)
        }
    }
}

@Composable
private fun Ingredients(state: MealPlanUiState, modifier: Modifier = Modifier) {
    val missing = state.missing.size
    val facts =
        if (missing in 1..<state.toBuy.size) {
            pluralStringResource(R.plurals.plan_week_missing, missing, missing)
        } else {
            val recipes = state.recipesAhead.size
            val items = state.toBuy.values.sum()
            val dishes = pluralStringResource(R.plurals.plan_week_dishes, recipes, recipes)
            dishes + SEPARATOR + pluralStringResource(R.plurals.plan_week_items, items, items)
        }
    Column(modifier) {
        Text(ingredientsTitle(state), AromaTheme.type.group)
        Text(facts, AromaTheme.type.meta, Modifier.padding(top = 2.dp))
    }
}

/** Once all of it is on the list, a tick says so and leads there. Of a week that is on it in part, only the rest is added. */
@Composable
private fun ToList(state: MealPlanUiState, actions: MealPlanActions, modifier: Modifier = Modifier) {
    AnimatedContent(state.missing.isEmpty(), modifier, transitionSpec = { fadeThrough() }, label = "weekOnList") { all ->
        if (all) {
            TextAction(stringResource(R.string.recipe_on_list), actions.onOpenList, done = true)
        } else {
            SecondaryButton(stringResource(R.string.plan_to_list), actions.onShopWeek, compact = true, icon = R.drawable.ic_basket_add)
        }
    }
}

@Composable
internal fun AgendaSkeleton(days: Int, modifier: Modifier = Modifier) {
    Column(modifier) {
        Skeleton(
            Modifier
                .padding(horizontal = BarMargin)
                .padding(bottom = DayGap / 2)
                .fillMaxWidth()
                .height(if (LocalWindowLayout.current.shortHeight) TodayLow else TodayHigh),
            AromaTheme.shapes.large,
        )
        repeat(days) {
            Row(
                Modifier.padding(horizontal = PageMargin, vertical = DayGap / 2),
                horizontalArrangement = Arrangement.spacedBy(DateGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.width(DateColumn), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                    SkeletonLine(Modifier.width(Space.s24))
                    SkeletonLine(Modifier.width(Space.s32))
                }
                SkeletonRow(Modifier.weight(1f))
            }
        }
    }
}

private const val LOADING_DAYS = 4
