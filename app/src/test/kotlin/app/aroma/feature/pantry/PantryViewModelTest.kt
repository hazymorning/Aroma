package app.aroma.feature.pantry

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import app.aroma.testing.until
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class PantryViewModelTest {
    @get:Rule
    val screen = ScreenTest()

    @Test
    fun `what is missing goes on the list with its amount, and only once`() {
        val ingredients = listOf("250 g Nudeln", "1 TL Salz", "30 g Pinienkerne", "80 g Rucola")
        val pasta = screen.addRecipe("Nudeln mit Rucola", ingredients = ingredients)
        val list = screen.addList("Wocheneinkauf", "Rucola")
        pantry { model ->
            val events = mutableListOf<PantryEvent>()
            model.viewModelScope.launch { model.events.toList(events) }
            model.choose("Nudeln")
            val match = model.page.matches.single()
            assertEquals(listOf("Pinienkerne", "Rucola"), match.missing)

            repeat(2) { model.buy(match.recipe) }

            until { model.page.onList == setOf(pasta.id) }
            model.buy(match.recipe)
            until { events.isNotEmpty() }
            assertEquals(listOf("Rucola", "30 g Pinienkerne"), stored(list))
            assertEquals(listOf(PantryEvent.AddedToList("Wocheneinkauf")), events)
        }
    }

    @Test
    fun `what is typed before the food that is tapped comes along, and what no recipe uses stays as it is typed`() {
        screen.addRecipe("Auflauf", ingredients = listOf("2 Zucchini", "200 g Feta", "3 Zwiebeln"))
        pantry { model ->
            fun type(text: String) {
                model.onQueryChange(text)
                until { model.page.query == text }
            }
            type("Zucchini, f")
            model.choose("Feta")
            assertEquals(listOf("Zucchini", "Feta"), model.page.have)

            type("Zwiebeln, f")
            model.toggle("Feta")
            until { model.page.have == listOf("Zucchini", "Zwiebeln") }
            type("Zucchini Feta Zw")
            model.choose("Feta")

            type("Quitten,")
            model.add()
            until { model.page.have.size == 4 }
            assertEquals("Quitten", model.page.have.last())
        }
    }

    private val PantryViewModel.page get() = state.value

    private fun PantryViewModel.choose(food: String) {
        toggle(food)
        until { food in page.have }
    }

    private fun stored(list: String): List<String> =
        with(screen.container) { checkNotNull(runBlocking { shopping.list(list).first() }).items.map { it.note } }

    private fun pantry(test: (PantryViewModel) -> Unit) {
        val model = with(screen.container) { PantryViewModel(pantry, recipes, shopping, settings, SavedStateHandle()) }
        model.viewModelScope.launch { model.state.collect {} }
        until { model.page.run { isLoaded && !isReading } }
        test(model)
        model.viewModelScope.cancel()
    }
}
