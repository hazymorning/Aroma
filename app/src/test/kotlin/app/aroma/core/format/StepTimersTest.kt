package app.aroma.core.format

import org.junit.Assert.assertEquals
import org.junit.Test

class StepTimersTest {
    private fun seconds(text: String) = DurationDetector.detect(text).map { it.seconds to it.upTo }

    @Test
    fun `mixed numbers and halves start the whole timer`() =
        listOf(
            "Bake for 1 1/2 hours." to (5400 to null),
            "1½ Stunden gehen lassen." to (5400 to null),
            "Anderthalb Stunden schmoren." to (5400 to null),
            "Simmer 2 1/2 to 3 hours." to (9000 to 10800),
            "Eine halbe Minute rühren." to (30 to null),
            "Rest for half an hour." to (1800 to null),
            "Rest for a quarter of an hour." to (900 to null),
            "Rest for 3/4 of an hour." to (2700 to null),
            "Bake for an hour and a half." to (5400 to null),
            "Bake for an hour and a quarter." to (4500 to null),
            "Eine Viertelstunde ziehen lassen." to (900 to null),
            "Drei viertel Stunden backen." to (2700 to null),
            "3 Viertelstunden ruhen lassen." to (2700 to null),
            "Bake at 350 1/2 hour." to (1800 to null),
            "Microwave for 1:30 sec." to (90 to null),
        ).forEach { (text, time) -> assertEquals(text, listOf(time), seconds(text)) }

    @Test
    fun `a second layer is no timer`() = assertEquals(emptyList<Any>(), seconds("Add a second layer of pasta."))

    @Test
    fun `digits set in bold in a post start no timer`() = assertEquals(emptyList<Any>(), seconds("𝟭𝟬 Minuten backen."))
}
