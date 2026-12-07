package app.aroma.widget

import android.content.Context
import androidx.annotation.StringRes
import app.aroma.R
import app.aroma.core.model.Aisle
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.RecipeTime
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import java.time.LocalDate
import java.time.LocalTime

/** Picker sample in the app's language, timed after lunch so dinner leads, with most of the week planned. */
internal fun previewToday(context: Context): TodayState {
    val today = LocalDate.now()

    fun meal(
        id: Int,
        date: LocalDate,
        type: MealType,
        @StringRes name: Int,
        minutes: Int,
    ) = MealPlanEntry(
        id.toString(),
        date,
        type,
        title = "",
        note = "",
        recipe = RecipeSummary(id = "preview-$id", name = context.getString(name), totalTime = RecipeTime(minutes = minutes)),
    )
    val entries =
        listOf(
            meal(1, today, MealType.Lunch, R.string.widget_preview_lunch, minutes = 40),
            meal(2, today, MealType.Dinner, R.string.widget_preview_dinner, minutes = 75),
            meal(3, today, MealType.Dessert, R.string.widget_preview_dessert, minutes = 50),
            meal(4, today.plusDays(1), MealType.Dinner, R.string.widget_preview_tomorrow, minutes = 35),
            meal(5, today.plusDays(2), MealType.Dinner, R.string.widget_preview_risotto, minutes = 45),
            meal(6, today.plusDays(4), MealType.Dinner, R.string.widget_preview_tray_bake, minutes = 50),
        )
    return TodayState.Ready(todayPlan(entries, today.atTime(PREVIEW_TIME)), hero = null, thumbnails = emptyMap())
}

/** Picker sample in the app's language, with the shopping begun so its bar shows. */
internal fun previewShoppingList(context: Context): ShoppingList {
    val produce = Aisle("produce", context.getString(R.string.widget_preview_produce))
    val dairy = Aisle("dairy", context.getString(R.string.widget_preview_dairy))
    val baking = Aisle("baking", context.getString(R.string.widget_preview_baking))

    fun item(
        position: Int,
        @StringRes name: Int,
        aisle: Aisle,
        checked: Boolean = false,
    ) = ShoppingItem(
        id = "preview-$position",
        listId = PREVIEW_LIST,
        note = context.getString(name),
        checked = checked,
        position = position,
        aisle = aisle,
    )
    return ShoppingList(
        id = PREVIEW_LIST,
        name = context.getString(R.string.widget_preview_list),
        items =
            listOf(
                item(0, R.string.widget_preview_apples, produce),
                item(1, R.string.widget_preview_lemons, produce, checked = true),
                item(2, R.string.widget_preview_milk, dairy),
                item(3, R.string.widget_preview_butter, dairy),
                item(4, R.string.widget_preview_flour, baking),
            ),
        aisles = listOf(produce, dairy, baking),
    )
}

private val PREVIEW_TIME: LocalTime = LocalTime.of(15, 0)
private const val PREVIEW_LIST = "preview"
