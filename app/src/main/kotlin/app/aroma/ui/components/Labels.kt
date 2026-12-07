package app.aroma.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.model.Meal
import app.aroma.core.model.MealType
import app.aroma.core.model.Staple
import app.aroma.data.settings.IngredientsInSteps

@StringRes
fun MealType.labelRes(): Int =
    when (this) {
        MealType.Breakfast -> R.string.meal_breakfast
        MealType.Lunch -> R.string.meal_lunch
        MealType.Dinner -> R.string.meal_dinner
        MealType.Side -> R.string.meal_side
        MealType.Snack -> R.string.meal_snack
        MealType.Drink -> R.string.meal_drink
        MealType.Dessert -> R.string.meal_dessert
    }

@Composable
@ReadOnlyComposable
fun mealTypeLabel(type: MealType): String = stringResource(type.labelRes())

/** Today's meal as Home's Today box and the Today widget name it, e.g. "Heute Abend". */
fun Resources.todayMealLabel(type: MealType): String =
    when (type) {
        MealType.Breakfast -> getString(R.string.home_today_breakfast)
        MealType.Lunch -> getString(R.string.home_today_lunch)
        MealType.Dinner -> getString(R.string.home_today_dinner)
        else -> getString(R.string.home_today_other, getString(type.labelRes()))
    }

/** Same label the meal plan uses, which also names the category created for it. */
@Composable
@ReadOnlyComposable
fun mealLabel(meal: Meal): String = mealTypeLabel(meal.mealType)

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

/** Staple name as used mid-sentence, e.g. "salt" in English, "Salz" in German. */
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

/** Joins [items] as in a sentence, e.g. "cream, feta and parmesan". */
@Composable
@ReadOnlyComposable
fun spokenList(items: List<String>): String {
    if (items.size <= 1) return items.firstOrNull().orEmpty()
    return stringResource(R.string.list_last, items.dropLast(1).joinToString(", "), items.last())
}
