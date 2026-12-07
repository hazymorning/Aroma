package app.aroma.feature.shopping

import app.aroma.core.model.ShoppingItem
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class ShoppingScreenTest {
    @get:Rule
    val screen = ScreenTest()

    /** The stored items of list [id]. */
    private fun kept(id: String): List<ShoppingItem> = screen.now(screen.container.shopping.list(id))?.items.orEmpty()

    @Test
    fun `two quick ticks on an item leave it as it was`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier")
        val shopping = open()
        val (milk, eggs) = shopping.items()

        shopping.toggle(milk)
        shopping.toggle(milk)
        shopping.toggle(eggs)
        screen.advanceBy(SETTLE_MILLIS)
        screen.until { kept(list).named("Eier").checked }

        assertFalse(kept(list).named("Milch").checked)
        assertFalse(shopping.state.value.isChecked(shopping.items().first { it.id == milk.id }))
    }

    @Test
    fun `an item deleted and brought back is on the list once, as it was`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier", checked = setOf("Eier"))
        val shopping = open()
        val messages = screen.collect(shopping.events)

        shopping.delete(shopping.items().single { it.note == "Eier" })
        screen.until { messages.isNotEmpty() }
        screen.until { kept(list).size == 1 }
        shopping.undoRemove((messages.single() as ShoppingEvent.Deleted).removed)

        screen.until { kept(list).size == 2 }
        assertTrue(kept(list).named("Eier").checked)
        screen.awaitState(shopping.state) { it.list?.items?.size == 2 }
        assertEquals(listOf("Eier", "Milch"), shopping.items().map { it.note }.sorted())
    }

    @Test
    fun `deleting an item says so even to a page that starts listening only afterwards`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier")
        val shopping = open()
        val milk = shopping.items().first()

        shopping.delete(milk)
        screen.until { kept(list).size == 1 }
        val messages = screen.collect(shopping.events)
        screen.until { messages.isNotEmpty() }

        assertEquals(1, (messages.single() as ShoppingEvent.Deleted).removed.count)
    }

    @Test
    fun `a list pasted line by line becomes an item per line`() {
        val list = screen.addList("Wocheneinkauf", "Milch")
        val shopping = open()

        shopping.onNewItemChange("Eier\n\n  Brot \nÄpfel")
        shopping.addItem()

        screen.until { kept(list).size == 4 }
        assertEquals(listOf("Milch", "Eier", "Brot", "Äpfel"), kept(list).sortedBy { it.position }.map { it.note })
        assertEquals("", shopping.state.value.newItem)
    }

    @Test
    fun `everything is ticked off at once, and one undo puts it all back`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier", "Brot", checked = setOf("Brot"))
        val shopping = open()
        val messages = screen.collect(shopping.events)

        shopping.checkAll()
        screen.until { messages.isNotEmpty() }
        val ticked = messages.single() as ShoppingEvent.CheckedAll
        assertEquals("what was done already stays out of it", 2, ticked.ids.size)
        screen.until { kept(list).all { it.checked } }

        shopping.undoChecks(ticked)
        screen.until { kept(list).count { it.checked } == 1 }
        assertTrue(kept(list).named("Brot").checked)
    }

    @Test
    fun `an item ticked a moment ago is put back with everything else`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier", checked = setOf("Eier"))
        val shopping = open()
        val milk = shopping.items().first { it.note == "Milch" }

        shopping.toggle(milk)
        shopping.putAllBack()

        screen.awaitState(shopping.state) { state -> state.settlingChecks.isEmpty() && state.list?.items?.none { it.checked } == true }
        screen.until { kept(list).none { it.checked } }
    }

    @Test
    fun `clearing what is done says how much went, and undo brings it back`() {
        val list = screen.addList("Wocheneinkauf", "Milch", "Eier", "Brot", checked = setOf("Eier", "Brot"))
        val shopping = open()
        val messages = screen.collect(shopping.events)

        shopping.clearChecked()
        screen.until { messages.isNotEmpty() }
        val cleared = messages.single() as ShoppingEvent.Cleared
        assertEquals(2, cleared.removed.count)
        screen.until { kept(list).size == 1 }

        shopping.undoRemove(cleared.removed)
        screen.until { kept(list).size == 3 }
        assertEquals(listOf("Brot", "Eier"), kept(list).filter { it.checked }.map { it.note }.sorted())
    }

    @Test
    fun `the planned week's ingredients go onto the list shown`() {
        val soup = screen.addRecipe("Linsensuppe", ingredients = listOf("200 g rote Linsen", "1 Zwiebel"))
        screen.plan(LocalDate.now(screen.clock).plusDays(1), soup)
        val list = screen.addList("Wocheneinkauf", "Milch")
        val shopping = open()
        val messages = screen.collect(shopping.events)

        shopping.addFromPlan()

        screen.until { messages.isNotEmpty() }
        assertEquals(listOf(ShoppingEvent.AddedFromPlan(1, "Wocheneinkauf")), messages)
        assertEquals(listOf("1 Zwiebel", "200 g rote Linsen", "Milch"), kept(list).map { it.note }.sorted())
    }

    @Test
    fun `the very first item starts a list, and the page shows it`() {
        val shopping = screen.shopping()
        screen.awaitState(shopping.state) { !it.isLoading }

        shopping.onNewItemChange("Milch")
        shopping.addItem()

        val shown = screen.awaitState(shopping.state) { it.list?.items?.isNotEmpty() == true }
        assertEquals(listOf("Milch"), shown.list?.items?.map { it.note })
        assertEquals(1, screen.now(screen.container.shopping.lists()).size)
    }

    @Test
    fun `an empty list offers the week's ingredients only once a recipe is planned`() {
        screen.addList("Wocheneinkauf")
        val shopping = screen.shopping()
        screen.awaitState(shopping.state) { !it.isLoading }
        assertEquals(0, shopping.state.value.plannedRecipes)

        screen.plan(LocalDate.now(screen.clock).plusDays(1), screen.addRecipe("Linsensuppe"))

        screen.awaitState(shopping.state) { it.plannedRecipes == 1 }
    }

    private fun open(): ShoppingViewModel {
        val shopping = screen.shopping()
        screen.awaitState(shopping.state) { it.list?.items?.isNotEmpty() == true }
        return shopping
    }

    private fun ShoppingViewModel.items(): List<ShoppingItem> = state.value.list?.items ?: emptyList()

    private fun List<ShoppingItem>.named(note: String) = single { it.note == note }

    private companion object {
        /** Matches the delay before a checked row moves and its change is saved. */
        const val SETTLE_MILLIS = 450L
    }
}
