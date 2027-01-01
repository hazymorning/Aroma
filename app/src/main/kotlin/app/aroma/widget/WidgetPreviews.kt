package app.aroma.widget

import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import app.aroma.R
import app.aroma.core.model.Aisle
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import java.time.LocalDate

/** For the samples in the widget picker. Android stores their pictures as files, which can't hold a mask without colours. */
internal class SampleContext(context: Context) : ContextWrapper(context)

/** The sample in the widget picker: an afternoon, so dinner leads, with most of the week planned. */
internal fun previewToday(context: Context): TodayState {
    val today = LocalDate.now()

    fun dish(
        @StringRes name: Int,
        date: LocalDate,
        meal: Meal,
        minutes: Int,
    ): MealPlanEntry {
        val recipe = RecipeSummary(id = "$name", name = context.getString(name), totalTime = RecipeTime(minutes))
        return MealPlanEntry(id = "$name", date, meal, title = "", note = "", recipe)
    }
    val entries =
        listOf(
            dish(R.string.widget_preview_lunch, today, Meal.Lunch, minutes = 40),
            dish(R.string.widget_preview_dinner, today, Meal.Dinner, minutes = 35),
            dish(R.string.widget_preview_dessert, today, Meal.Dessert, minutes = 50),
            dish(R.string.widget_preview_tomorrow, today.plusDays(1), Meal.Dinner, minutes = 75),
            dish(R.string.widget_preview_risotto, today.plusDays(2), Meal.Dinner, minutes = 45),
            dish(R.string.widget_preview_tray_bake, today.plusDays(4), Meal.Dinner, minutes = 50),
        )
    return TodayState(todayPlan(entries, today.atTime(15, 0)), nextPhoto = null, thumbnails = emptyMap())
}

/** The sample in the widget picker. */
internal fun previewShoppingList(context: Context): ShoppingList {
    val produce = Aisle("produce", context.getString(R.string.widget_preview_produce))
    val dairy = Aisle("dairy", context.getString(R.string.widget_preview_dairy))
    val baking = Aisle("baking", context.getString(R.string.widget_preview_baking))

    fun item(
        @StringRes name: Int,
        aisle: Aisle,
        amount: Double = 0.0,
        checked: Boolean = false,
    ) = ShoppingItem(id = "$name", listId = "", quantity = amount, note = context.getString(name), checked = checked, aisle = aisle)
    return ShoppingList(
        id = "",
        name = context.getString(R.string.widget_preview_list),
        items =
            listOf(
                item(R.string.widget_preview_apples, produce, amount = 6.0),
                item(R.string.widget_preview_lemons, produce, amount = 2.0, checked = true),
                item(R.string.widget_preview_milk, dairy),
                item(R.string.widget_preview_butter, dairy),
                item(R.string.widget_preview_flour, baking),
            ),
        aisles = listOf(produce, dairy, baking),
    )
}
