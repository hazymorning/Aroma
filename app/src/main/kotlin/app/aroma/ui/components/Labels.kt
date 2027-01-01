package app.aroma.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.Meal
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Staple
import app.aroma.data.settings.IngredientsInSteps
import java.util.Locale

@StringRes
fun cookLabelRes(isCooking: Boolean): Int = if (isCooking) R.string.recipe_keep_cooking else R.string.recipe_start_cooking

@StringRes
fun Meal.labelRes(): Int =
    when (this) {
        Meal.Breakfast -> R.string.meal_breakfast
        Meal.Lunch -> R.string.meal_lunch
        Meal.Dinner -> R.string.meal_dinner
        Meal.Side -> R.string.meal_side
        Meal.Snack -> R.string.meal_snack
        Meal.Drink -> R.string.meal_drink
        Meal.Dessert -> R.string.meal_dessert
    }

@Composable
@ReadOnlyComposable
fun mealLabel(meal: Meal): String = stringResource(meal.labelRes())

@StringRes
fun OrganizerKind.deletedRes(): Int =
    when (this) {
        OrganizerKind.Category -> R.string.cookbook_category_deleted
        OrganizerKind.Tag -> R.string.cookbook_tag_deleted
    }

fun Resources.todayMealLabel(meal: Meal): String =
    when (meal) {
        Meal.Breakfast -> getString(R.string.home_today_breakfast)
        Meal.Lunch -> getString(R.string.home_today_lunch)
        Meal.Dinner -> getString(R.string.home_today_dinner)
        else -> getString(R.string.home_today_other, getString(meal.labelRes()))
    }

@StringRes
fun MeasureSystem.labelRes(): Int =
    when (this) {
        MeasureSystem.AsWritten -> R.string.measures_as_written
        MeasureSystem.Metric -> R.string.measures_metric
        MeasureSystem.US -> R.string.measures_us
    }

@StringRes
fun IngredientsInSteps.labelRes(): Int =
    when (this) {
        IngredientsInSteps.None -> R.string.ingredients_in_steps_none
        IngredientsInSteps.Used -> R.string.ingredients_in_steps_used
        IngredientsInSteps.All -> R.string.ingredients_in_steps_all
    }

@StringRes
fun Staple.labelRes(): Int =
    when (this) {
        Staple.Salt -> R.string.staple_salt
        Staple.Pepper -> R.string.staple_pepper
        Staple.Oil -> R.string.staple_oil
        Staple.Water -> R.string.staple_water
        Staple.Spices -> R.string.staple_spices
        Staple.Sugar -> R.string.staple_sugar
        Staple.Flour -> R.string.staple_flour
        Staple.Butter -> R.string.staple_butter
        Staple.Eggs -> R.string.staple_eggs
        Staple.Milk -> R.string.staple_milk
        Staple.Vinegar -> R.string.staple_vinegar
        Staple.Stock -> R.string.staple_stock
        Staple.Mustard -> R.string.staple_mustard
        Staple.Honey -> R.string.staple_honey
    }

/** The name of a food inside a sentence. English writes it small there, unless it begins with capitals as "BBQ sauce" does. */
fun String.withinSentence(locale: Locale): String =
    if (locale.language == "de" || drop(1).firstOrNull()?.isUpperCase() == true) this else replaceFirstChar { it.lowercase(locale) }

@Composable
@ReadOnlyComposable
fun spokenList(items: List<String>): String {
    if (items.size <= 1) return items.firstOrNull().orEmpty()
    return stringResource(R.string.list_last, items.dropLast(1).joinToString(", "), items.last())
}
