package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.DayMark
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.surface
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.PressTint
import app.aroma.ui.theme.Space
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.time.Duration.Companion.days

/** Both halves of the week side by side, where one column would leave most of the window empty. The day in focus can be [asked] for. */
internal fun LazyListScope.weekInHalves(
    state: MealPlanUiState,
    actions: MealPlanActions,
    stacked: Boolean,
    asked: BringIntoViewRequester,
) {
    item(key = "week") {
        Row(Modifier.clearOfBars().pageColumn(PageMaxWidth)) {
            if (state.isLoading) {
                repeat(2) { AgendaSkeleton(FIRST_HALF, Modifier.weight(1f)) }
            } else {
                val days: @Composable (List<MealPlanDay>) -> Unit = { half ->
                    half.forEachIndexed { index, day ->
                        val focus = if (day.date == state.focus) Modifier.bringIntoViewRequester(asked) else Modifier
                        key(day.date) { AgendaDay(day, state.today, actions, stacked, first = index == 0, focus) }
                    }
                }
                Column(Modifier.weight(1f)) { days(state.days.take(FIRST_HALF)) }
                Column(Modifier.weight(1f)) {
                    days(state.days.drop(FIRST_HALF))
                    if (state.hasWeekEnd) WeekEnd(state, actions, Modifier.padding(top = Space.s20))
                }
            }
        }
    }
}

private const val FIRST_HALF = 4

/** Seven columns, today's on a surface of its own. */
internal fun LazyListScope.weekGrid(state: MealPlanUiState, actions: MealPlanActions) {
    item(key = "week") {
        val today = if (state.isLoading) NONE else state.days.indexOfFirst { it.date == state.today }
        val place = Modifier.clearOfBars().pageColumn(PageMaxWidth)
        DayColumns(today, place.padding(horizontal = PageMargin - ColumnPadding)) {
            if (state.isLoading) {
                repeat(DayOfWeek.entries.size) { DaySkeleton() }
            } else {
                state.days.forEach { DayColumn(it, state.today, actions) }
            }
        }
    }
    if (state.hasWeekEnd) {
        item(key = "end") {
            val place = Modifier.animateRow(this).clearOfBars().pageColumn(PageMaxWidth)
            WeekEnd(state, actions, place.padding(top = Space.s24, start = PageMargin - BarMargin, end = PageMargin - BarMargin))
        }
    }
}

/** All of one width. The one of [today] has a ground of its own, so it is as high as the highest. */
@Composable
private fun DayColumns(today: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Layout(content, modifier) { days, constraints ->
        val width = constraints.maxWidth / days.size
        val own = constraints.copy(minWidth = width, maxWidth = width, minHeight = ColumnHeight.roundToPx())
        val others = days.mapIndexed { index, day -> if (index == today) null else day.measure(own) }
        val height = others.maxOf { it?.height ?: 0 }
        val columns = others.mapIndexed { index, day -> day ?: days[index].measure(own.copy(minHeight = height)) }
        layout(constraints.maxWidth, columns.maxOf { it.height }) {
            columns.forEachIndexed { index, day -> day.placeRelative(index * width, 0) }
        }
    }

private const val NONE = -1

@Composable
private fun DayColumn(day: MealPlanDay, today: LocalDate, actions: MealPlanActions) {
    val ground = if (day.date == today) Modifier.surface(AromaTheme.shapes.card) else Modifier
    Column(ground.fillMaxWidth().padding(horizontal = ColumnPadding, vertical = Space.s16)) {
        DayMark(day.date, today, Modifier.padding(horizontal = Space.s4))
        RowsInMotion(day.entries, key = { it.id }) { entry ->
            PlannedDish(entry, today, actions, Modifier.fillMaxWidth().padding(top = Space.s16), standing = true)
        }
        AnimatedVisibility(day.entries.isEmpty(), enter = RoomOpens, exit = RoomCloses) {
            if (day.date < today) {
                val place = Modifier.padding(start = Space.s4, top = Space.s16)
                Text(stringResource(R.string.plan_nothing_planned), AromaTheme.type.meta, place)
            } else {
                FreePlace(day.date, onAdd = { actions.onAdd(day.date) })
            }
        }
    }
}

@Composable
private fun FreePlace(date: LocalDate, onAdd: () -> Unit) {
    val label = addLabel(date)
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.s16)
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onAdd)
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(STANDING_PHOTO)
                .surface(AromaTheme.shapes.thumbnail)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) { DecorativeIcon(R.drawable.ic_add, colors.inkSecondary) }
        Text(stringResource(R.string.plan_free), AromaTheme.type.meta, Modifier.padding(start = Space.s4, top = Space.s8))
    }
}

@Composable
private fun DaySkeleton() {
    Column(Modifier.padding(horizontal = ColumnPadding, vertical = Space.s16), verticalArrangement = Arrangement.spacedBy(Space.s16)) {
        SkeletonLine(Modifier.fillMaxWidth(DAY_SHARE))
        Skeleton(Modifier.fillMaxWidth().aspectRatio(STANDING_PHOTO), AromaTheme.shapes.thumbnail)
        SkeletonLine(Modifier.fillMaxWidth(NAME_SHARE))
    }
}

/** The shape of the photos in the columns of a wide window. */
internal const val STANDING_PHOTO = 0.86f
private val ColumnPadding = 10.dp
private val ColumnHeight = 360.dp
private const val DAY_SHARE = 0.3f
private const val NAME_SHARE = 0.8f
