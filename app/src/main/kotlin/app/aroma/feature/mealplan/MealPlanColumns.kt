package app.aroma.feature.mealplan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.MEAL_PHOTO
import app.aroma.ui.components.PlusPlace
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressScale
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardCaptionTop
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.Space
import java.time.DayOfWeek
import java.time.LocalDate

internal fun LazyListScope.weekGrid(state: MealPlanUiState, actions: MealPlanActions) {
    item(key = "week") {
        Row(
            Modifier.pageColumn(PageMaxWidth).padding(horizontal = PageMargin),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            if (state.isLoading) {
                repeat(DayOfWeek.entries.size) { DaySkeleton(Modifier.weight(1f)) }
            } else {
                state.days.forEach { day ->
                    DayColumn(day, state.today, invited = day.date == state.invitedDay, actions, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DayColumn(
    day: MealPlanDay,
    today: LocalDate,
    invited: Boolean,
    actions: MealPlanActions,
    modifier: Modifier = Modifier,
) {
    val past = day.date < today
    val add = { actions.onAdd(day.date) }
    Column(modifier) {
        DayMark(day.date, today)
        RowsInMotion(day.entries, key = { it.id }, Modifier.padding(top = Space.s12)) { entry ->
            PlannedMeal(entry, past, actions, Modifier.padding(bottom = GridRowGap))
        }
        if (past) return@Column
        if (day.entries.isEmpty()) {
            MealPlace(addLabel(day.date), invited, add)
        } else {
            IconButton(R.drawable.ic_add, addLabel(day.date), add, Modifier.offset(x = -IconButtonReach))
        }
    }
}

@Composable
private fun MealPlace(label: String, invited: Boolean, onClick: () -> Unit) {
    val tint = if (invited) AromaTheme.colors.accent else AromaTheme.colors.inkTertiary
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        PlusPlace(interaction, AromaTheme.shapes.cardImage, Modifier.fillMaxWidth().aspectRatio(MEAL_PHOTO), tint = tint)
        if (invited) {
            Text(
                stringResource(R.string.plan_dish),
                style = AromaTheme.type.label,
                color = tint,
                modifier = Modifier.padding(top = CardCaptionTop),
            )
        }
    }
}

@Composable
private fun DaySkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonLine(Modifier.fillMaxWidth(DAY_SHARE))
        Skeleton(
            Modifier.padding(top = Space.s16).fillMaxWidth().aspectRatio(MEAL_PHOTO),
            shape = AromaTheme.shapes.cardImage,
        )
        SkeletonLine(Modifier.padding(top = Space.s12).fillMaxWidth())
    }
}

private const val DAY_SHARE = 0.4f
