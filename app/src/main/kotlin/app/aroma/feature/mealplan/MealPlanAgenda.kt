package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.aroma.ui.components.CompactButtonReach
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.PlusPlace
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate

internal sealed interface AgendaLine {
    val key: String

    /** Days of this week that are over, on one line until they are opened. */
    data class Past(val days: List<MealPlanDay>) : AgendaLine {
        override val key get() = "past"
    }

    /** A day with its first meal, or the place for one. */
    data class Day(val day: MealPlanDay) : AgendaLine {
        override val key get() = "day-${day.date}"
    }

    data class FurtherMeal(val entry: MealPlanEntry) : AgendaLine {
        override val key get() = "meal-${entry.date}-${entry.id}"
    }
}

/** A day of this week that is over stays only if something was planned: there is nothing else to look back on. */
internal fun MealPlanUiState.agendaLines(pastOpen: Boolean): List<AgendaLine> {
    val (over, toCome) = if (showsToday) days.partition { it.date < today } else emptyList<MealPlanDay>() to days
    val past = over.filter { it.entries.isNotEmpty() }
    val folded = past.size >= FOLD_FROM && !pastOpen
    val lines =
        (if (folded) toCome else past + toCome).flatMap { day ->
            listOf(AgendaLine.Day(day)) + day.entries.drop(1).map(AgendaLine::FurtherMeal)
        }
    return if (folded) listOf(AgendaLine.Past(past)) + lines else lines
}

private const val FOLD_FROM = 2

internal fun LazyListScope.agenda(state: MealPlanUiState, actions: MealPlanActions) {
    if (state.isLoading) {
        item(key = "loading") { AgendaSkeleton(Modifier.skeletonRow(this).pageColumn()) }
        return
    }
    val lines = state.agendaLines(state.pastOpen)
    itemsIndexed(lines, key = { _, line -> line.key }, contentType = { _, line -> line::class }) { index, line ->
        val modifier = Modifier.animateOpenRow(this).pageColumn()
        when (line) {
            is AgendaLine.Past -> {
                PastDays(line.days, actions.onOpenPast, modifier)
            }

            is AgendaLine.Day -> {
                val leads = index == 0 || lines[index - 1] is AgendaLine.Past
                val invited = line.day.date == state.invitedDay
                DayLine(line.day, state.today, invited, actions, modifier.padding(top = if (leads) 0.dp else DayGap))
            }

            is AgendaLine.FurtherMeal -> {
                val beside = PageMargin + markWidth() + MarkGap
                AgendaMeal(line.entry, state.today, actions, modifier.padding(start = beside, top = MealGap))
            }
        }
    }
    val recipes = state.weekRecipeIds.size
    if (recipes > 0) {
        item(key = "shop") {
            WeekIngredients(
                recipes = recipes,
                items = state.weekItems,
                onShop = actions.onShopWeek,
                modifier =
                    Modifier
                        .animateRow(this)
                        .pageColumn()
                        .padding(start = PageMargin, end = PageMargin, top = SectionGap),
            )
        }
    }
}

/** On a day that is over there is no more to plan. */
@Composable
private fun DayLine(
    day: MealPlanDay,
    today: LocalDate,
    invited: Boolean,
    actions: MealPlanActions,
    modifier: Modifier = Modifier,
) {
    val add = { actions.onAdd(day.date) }
    Row(modifier.padding(start = PageMargin), verticalAlignment = Alignment.CenterVertically) {
        DayMark(day.date, today, Modifier.width(markWidth()))
        Spacer(Modifier.width(MarkGap))
        AnimatedContent(
            targetState = day.entries.firstOrNull(),
            contentKey = { it?.id },
            transitionSpec = {
                fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) { _, _ -> snap() }
            },
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.weight(1f),
            label = "dayFirst",
        ) { first ->
            when {
                first != null -> AgendaMeal(first, today, actions) { IconButton(R.drawable.ic_add, addLabel(day.date), add) }
                day.date < today -> NothingPlanned()
                else -> PlanSlot(addLabel(day.date), invited, add)
            }
        }
    }
}

@Composable
private fun AgendaMeal(
    entry: MealPlanEntry,
    today: LocalDate,
    actions: MealPlanActions,
    modifier: Modifier = Modifier,
    add: @Composable () -> Unit = {},
) {
    val past = entry.date < today
    Row(
        modifier.padding(end = if (past) PageMargin else PageMargin - IconButtonReach),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlannedMeal(entry, past, actions, Modifier.weight(1f))
        if (!past) {
            Box(Modifier.padding(start = Space.s8).size(TouchTarget)) { add() }
        }
    }
}

@Composable
private fun PlanSlot(label: String, invited: Boolean, onClick: () -> Unit) {
    val tint = if (invited) AromaTheme.colors.accent else AromaTheme.colors.inkTertiary
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = PageMargin)
            .heightIn(min = MealPhotoSize)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(MealTextGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlusPlace(interaction, AromaTheme.shapes.thumbnail, Modifier.size(MealPhotoSize), Glyph.control, tint)
        if (invited) Text(stringResource(R.string.plan_dish), style = AromaTheme.type.label, color = tint, maxLines = 2)
    }
}

@Composable
private fun NothingPlanned() {
    Box(
        Modifier.padding(start = MealPhotoSize + MealTextGap, end = PageMargin).heightIn(min = MealPhotoSize),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(stringResource(R.string.plan_nothing_planned), style = AromaTheme.type.bodySmall, color = AromaTheme.colors.inkTertiary)
    }
}

@Composable
@ReadOnlyComposable
private fun markWidth(): Dp = DayMarkWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)

private val DayMarkWidth = 44.dp
private val MarkGap = Space.s12
private val MealTextGap = Space.s16
private val DayGap = Space.s24
private val MealGap = Space.s12

/** For example "Mo–Mi · 2 Gerichte". */
@Composable
private fun PastDays(days: List<MealPlanDay>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val dishes = days.sumOf { it.entries.size }
    val span = "${weekdayShort(days.first().date, locale)}–${weekdayShort(days.last().date, locale)}"
    val label = span + SEPARATOR + pluralStringResource(R.plurals.plan_week_dishes, dishes, dishes)
    Row(
        modifier
            .padding(horizontal = PageMargin)
            .padding(bottom = Space.s8)
            .clip(AromaTheme.shapes.round)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.plan_show_past), onClick = onOpen)
            .heightIn(min = TouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = AromaTheme.type.label, color = AromaTheme.colors.inkTertiary, modifier = Modifier.weight(1f))
        DecorativeIcon(R.drawable.ic_expand_more, AromaTheme.colors.inkTertiary)
    }
}

@Composable
private fun WeekIngredients(recipes: Int, items: Int?, onShop: () -> Unit, modifier: Modifier = Modifier) {
    val dishes = pluralStringResource(R.plurals.plan_week_dishes, recipes, recipes)
    val ingredients = items?.let { pluralStringResource(R.plurals.plan_week_items, it, it) }
    TonalBox(modifier, contentPadding = PaddingValues(horizontal = BoxPadding, vertical = BoxPadding - CompactButtonReach)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.padding(end = Space.s16, top = CompactButtonReach, bottom = CompactButtonReach)) {
                Text(stringResource(R.string.plan_week_ingredients), style = AromaTheme.type.label)
                Text(listOfNotNull(dishes, ingredients).joinToString(SEPARATOR), style = AromaTheme.type.meta)
            }
            SecondaryButton(stringResource(R.string.plan_to_list), onShop, compact = true)
        }
    }
}

@Composable
private fun AgendaSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(DayGap)) {
        repeat(LOADING_DAYS) {
            Row(horizontalArrangement = Arrangement.spacedBy(MarkGap), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(DayMarkWidth), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                    SkeletonLine(Modifier.width(Space.s20))
                    SkeletonLine(Modifier.width(Space.s24))
                }
                SkeletonRow(Modifier.weight(1f), MealPhotoSize)
            }
        }
    }
}

private const val LOADING_DAYS = 4
