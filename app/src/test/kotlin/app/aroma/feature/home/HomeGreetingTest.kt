package app.aroma.feature.home

import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class HomeGreetingTest {
    private val plain = listOf("Guten Abend", "Bereit zum Kochen?")
    private val asking = listOf("Was gibt’s heute Abend?", "Was kochen wir heute?")

    /** Days that pick, of the four greetings, the third: the first question. */
    private val questionDay = LocalDate.ofEpochDay(2)
    private val plainDay = LocalDate.ofEpochDay(1)

    @Test
    fun `a question the plan has answered gives its place to a plain greeting`() {
        assertEquals("Was gibt’s heute Abend?", greetingOf(plain, asking, questionDay, mayAsk = true))
        assertEquals("Guten Abend", greetingOf(plain, asking, questionDay, mayAsk = false))
    }

    @Test
    fun `a plain greeting stands whatever the plan says`() {
        assertEquals("Bereit zum Kochen?", greetingOf(plain, asking, plainDay, mayAsk = true))
        assertEquals("Bereit zum Kochen?", greetingOf(plain, asking, plainDay, mayAsk = false))
    }

    @Test
    fun `a greeting is said to the user by name, on a line of its own, before what closes it`() {
        assertEquals("Guten Abend,\nMara", addressed("Guten Abend", "Mara"))
        assertEquals("Was gibt’s heute Abend,\nMara?", addressed("Was gibt’s heute Abend?", " Mara "))
        assertEquals("Mahlzeit,\nMara!", addressed("Mahlzeit!", "Mara"))
        assertEquals("Guten Abend", addressed("Guten Abend", null))
        assertEquals("Guten Abend", addressed("Guten Abend", " "))
    }

    @Test
    fun `the evening asks about dinner only while none is planned for today, and not before the plan is known`() {
        val today = LocalDate.of(2026, 11, 29)

        fun state(vararg types: MealType, loading: Boolean = false) =
            HomeUiState(
                greeting = Greeting.Evening,
                date = today,
                week = types.mapIndexed { index, type -> MealPlanEntry(index.toString(), today, type, "Couscous-Taler", "", null) },
                isLoading = loading,
            )

        assertFalse(state(MealType.Dinner).mayAsk)
        assertTrue(state(MealType.Lunch).mayAsk)
        assertTrue(state().mayAsk)
        assertFalse(state(loading = true).mayAsk)
        assertFalse(state().copy(greeting = Greeting.Night).mayAsk)
    }
}
