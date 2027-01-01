package app.aroma.feature.shopping

import androidx.lifecycle.viewModelScope
import app.aroma.core.model.ShoppingItem
import app.aroma.data.AromaError
import app.aroma.testing.LocalData
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ShoppingViewModelTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `a check is saved before its item moves away`() =
        shopping { model ->
            val id = screen.addList("Wocheneinkauf", "Milch", "Brot")
            until { model.items().size == 2 }

            model.toggle(model.items().first())

            until { stored(id).map { it.checked } == listOf(true, false) }
            assertEquals(2, model.state.value.groups.open)
        }

    @Test
    fun `the ingredients of the plan start a list, and a double tap adds them once`() =
        shopping { model ->
            val ingredients = listOf("200 g Linsen", "100 g Reis")
            screen.plan(LocalDate.now(), screen.addRecipe("Linsen mit Reis", ingredients = ingredients))

            repeat(2) { model.addFromPlan() }

            until { model.items().size == 2 }
            model.addItem("Milch")
            until { model.items().size == 3 }
            assertEquals(ingredients + "Milch", model.items().map { it.note })
        }

    @Test
    fun `what the phone has no room for is reported and doesn't close Aroma`() =
        LocalData().use { full ->
            runBlocking { full.shopping.createList("Wocheneinkauf") }
            full.database.openHelper.writableDatabase
                .query("PRAGMA max_page_count = 1")
                .use { it.moveToFirst() }
            val model = ShoppingViewModel(full.shopping, screen.container.settings, full.mealPlans, full.recipes)
            val failures = mutableListOf<AromaError>()
            model.viewModelScope.launch { model.failures.toList(failures) }

            model.addItem("Milch ".repeat(5_000))

            until { failures.isNotEmpty() }
            assertTrue(failures.single() is AromaError.DeviceFull)
            model.viewModelScope.cancel()
        }

    private fun shopping(test: (ShoppingViewModel) -> Unit) {
        val model = with(screen.container) { ShoppingViewModel(shopping, settings, mealPlans, recipes) }
        model.viewModelScope.launch { model.state.collect {} }
        test(model)
        model.viewModelScope.cancel()
    }

    private fun ShoppingViewModel.items(): List<ShoppingItem> = state.value.run { list?.items.orEmpty() }

    private fun stored(id: String): List<ShoppingItem> {
        val lists = screen.container.shopping
        return checkNotNull(runBlocking { lists.list(id).first() }).items
    }
}
