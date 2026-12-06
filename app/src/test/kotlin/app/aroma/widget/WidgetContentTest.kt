package app.aroma.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.testing.unit.hasStartActivityClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasAnyDescendant
import androidx.glance.testing.unit.hasClickAction
import androidx.glance.testing.unit.hasContentDescriptionEqualTo
import androidx.glance.testing.unit.hasText
import androidx.glance.testing.unit.hasTextEqualTo
import androidx.test.core.app.ApplicationProvider
import app.aroma.core.model.Aisle
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.ui.navigation.LaunchRequest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** What each widget state shows and where a tap leads. */
@RunWith(RobolectricTestRunner::class)
class WidgetContentTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val today: LocalDate = LocalDate.of(2026, 11, 23)
    private val pasta = RecipeSummary("pasta", "Pasta")
    private val photo: Bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.RGB_565)
    private val plan =
        todayPlan(
            listOf(
                MealPlanEntry("1", today, MealType.Dinner, "", "", pasta),
                MealPlanEntry("2", today.plusDays(1), MealType.Lunch, "Leftovers", "", null),
            ),
            today.atTime(18, 0),
        )
    private val openPasta = LaunchRequest.Recipe(pasta.id).intent(context)

    private fun openPlan(day: LocalDate) = LaunchRequest.MealPlan(day).intent(context)

    @Test
    fun `the week names its days, and a planned recipe opens in the app and a note opens the plan`() =
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(DpSize(276.dp, 455.dp))
            setContext(context)
            provideComposable { TodayContent(TodayState.Ready(plan, null, emptyMap())) }

            onNode(hasText("Today")).assertExists()
            onNode(hasText("Tue")).assertExists()
            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("Pasta")))
                .assert(hasStartActivityClickAction(openPasta))
            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("Leftovers")))
                .assert(hasStartActivityClickAction(openPlan(today.plusDays(1))))
        }

    @Test
    fun `beside the next meal, each day of the week says whether something is planned and opens the plan`() =
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(cells(4, 2))
            setContext(context)
            provideComposable { TodayContent(TodayState.Ready(plan, photo, emptyMap())) }

            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("Pasta")))
                .assert(hasStartActivityClickAction(openPasta))
            onNode(hasContentDescriptionEqualTo("Tue 24, planned")).assert(hasStartActivityClickAction(openPlan(today.plusDays(1))))
            onNode(hasContentDescriptionEqualTo("Wed 25")).assert(hasStartActivityClickAction(openPlan(today.plusDays(2))))
        }

    @Test
    fun `one cell is the next meal's photo, named for screen readers, and opens its recipe`() =
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(cells(1, 1))
            setContext(context)
            provideComposable { TodayContent(TodayState.Ready(plan, photo, emptyMap())) }

            onNode(hasContentDescriptionEqualTo("Pasta")).assert(hasStartActivityClickAction(openPasta))
        }

    @Test
    fun `a day with nothing planned says so and opens the plan`() =
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(cells(2, 1))
            setContext(context)
            provideComposable { TodayContent(TodayState.Ready(todayPlan(emptyList(), today.atTime(9, 0)), null, emptyMap())) }

            onNode(hasTextEqualTo("Today")).assertExists()
            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("Nothing planned")))
                .assert(hasStartActivityClickAction(openPlan(today)))
        }

    @Test
    fun `without a shopping list, the widget says so and opens the shopping tab`() =
        runGlanceAppWidgetUnitTest {
            setAppWidgetSize(cells(2, 2))
            setContext(context)
            provideComposable { ShoppingContent(ShoppingState.NoLists, emptySet()) {} }

            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("No shopping list yet")))
                .assert(hasStartActivityClickAction(LaunchRequest.Shopping().intent(context)))
        }

    @Test
    fun `the list shows its aisles and what is in the basket, every item is checked off with a tap, and the plus adds to the list`() =
        runGlanceAppWidgetUnitTest {
            val produce = Aisle("produce", "Produce")
            val items =
                listOf(
                    ShoppingItem("apples", "list", note = "Apples", position = 0, aisle = produce),
                    ShoppingItem("lemons", "list", note = "2 lemons", checked = true, position = 1, aisle = produce),
                )
            setAppWidgetSize(DpSize(276.dp, 455.dp))
            setContext(context)
            provideComposable {
                ShoppingContent(ShoppingState.Ready(ShoppingList("list", "Weekly shop", items, listOf(produce))), setOf("lemons")) {}
            }

            onNode(hasContentDescriptionEqualTo("Weekly shop")).assertExists()
            onNode(hasText("1 of 2 in the basket")).assertExists()
            onNode(hasText("Produce")).assertExists()
            onNode(hasContentDescriptionEqualTo("Apples, not checked off")).assert(hasClickAction())
            onNode(hasContentDescriptionEqualTo("2 lemons, checked off")).assert(hasClickAction())
            onNode(hasClickAction() and hasAnyDescendant(hasContentDescriptionEqualTo("Weekly shop")))
                .assert(hasStartActivityClickAction(LaunchRequest.Shopping("list").intent(context)))
            onNode(hasContentDescriptionEqualTo("Add to the list"))
                .assert(hasStartActivityClickAction(LaunchRequest.Shopping("list", add = true).intent(context)))
        }
}
