package app.aroma.ui.components

import android.content.res.Resources
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate
import java.util.Locale

sealed interface Planning {
    data object Saving : Planning

    data class Offering(val day: LocalDate) : Planning

    data object Over : Planning
}

/** With an [offer], such as to put the ingredients on a list, the sheet stays open until the plan is saved and then shows it. */
@Composable
internal fun PlanSheet(
    today: LocalDate,
    onPlan: (LocalDate, Meal) -> Unit,
    onDismiss: () -> Unit,
    moved: MealPlanEntry? = null,
    planning: Planning? = null,
    offer: (@Composable ColumnScope.(HideThen) -> Unit)? = null,
) {
    var day by rememberSaveable { mutableStateOf(moved?.date ?: today) }
    var meal by rememberSaveable { mutableStateOf(moved?.meal ?: Meal.Dinner) }
    val planned = (planning as? Planning.Offering)?.day
    val title =
        when {
            planned != null -> R.string.plan_offer_title
            moved != null -> R.string.plan_move
            else -> R.string.recipe_add_to_plan
        }
    val skip: @Composable (HideThen) -> Unit = { hideThen ->
        TextAction(stringResource(R.string.plan_offer_skip), onClick = { hideThen(onDismiss) })
    }
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(title),
        meta = { if (planned != null) PlannedNote(planned, today) else PlanChoice(day, meal, today) },
        titleAction = skip.takeIf { planned != null },
    ) { hideThen ->
        LaunchedEffect(planning, onDismiss) { if (planning == Planning.Over) hideThen(onDismiss) }
        Column(Modifier.weight(1f, fill = false).animateContentSize(Motion.state())) {
            if (planned != null && offer != null) {
                offer(hideThen)
            } else {
                val plan = { onPlan(day, meal) }
                val label = stringResource(if (moved != null) R.string.plan_move else R.string.action_plan)
                SheetGroups(
                    button = {
                        SheetButton(label, onClick = { if (offer != null) plan() else hideThen(plan) }, loading = planning != null)
                    },
                ) {
                    SheetGroup(stringResource(R.string.plan_day)) { DayPicker(today, day, onSelect = { day = it }) }
                    MealGroup(meal, onSelect = { meal = it })
                }
            }
        }
    }
}

@Composable
internal fun MealGroup(meal: Meal, onSelect: (Meal) -> Unit) {
    SheetGroup(stringResource(R.string.plan_meal)) {
        ChoicePills(Meal.entries.map { mealLabel(it) }, selectedIndex = meal.ordinal, onSelect = { onSelect(Meal.entries[it]) })
    }
}

/** For example "Morgen · Abendessen". It names the month, which the calendar below leaves out. */
@Composable
private fun PlanChoice(day: LocalDate, meal: Meal, today: LocalDate) {
    val locale = currentLocale()
    val named =
        when (day) {
            today -> stringResource(R.string.home_today)
            today.plusDays(1) -> stringResource(R.string.home_tomorrow)
            else -> remember(day, locale) { longDate(day, locale) }
        }
    Text(named + SEPARATOR + mealLabel(meal), style = AromaTheme.type.bodySmall, maxLines = 2)
}

@Composable
private fun PlannedNote(day: LocalDate, today: LocalDate) {
    MetaLine(listOf(plannedText(LocalResources.current, day, today, currentLocale())), icon = R.drawable.ic_check, maxLines = 2)
}

/** Within a week the weekday is enough, further on the date is written out. */
fun plannedText(resources: Resources, day: LocalDate, today: LocalDate, locale: Locale): String =
    when (day) {
        today -> {
            resources.getString(R.string.home_planned_today)
        }

        today.plusDays(1) -> {
            resources.getString(R.string.planned_tomorrow)
        }

        else -> {
            val withinWeek = day > today && day < today.plusWeeks(1)
            resources.getString(R.string.recipe_planned, writtenDate(day, if (withinWeek) "EEEE" else "EEEEMMMMd", locale))
        }
    }
