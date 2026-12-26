package app.aroma.core.format

import app.aroma.core.model.RecipeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeTextTest {
    @Test
    fun `ISO 8601 durations read as minutes`() {
        assertEquals(ReadTime(80), TimeText.read("PT1H20M"))
        assertEquals(ReadTime(45), TimeText.read("PT45M"))
        assertEquals(ReadTime(120), TimeText.read("P0DT2H"))
        assertEquals(ReadTime(20), TimeText.read("PT0.3333333333333333H"))
        assertEquals(ReadTime(35), TimeText.read("P0Y0M0DT0H35M0.000S"))
        assertNull(recipeTime("PT"))
        assertEquals(ReadTime(2), TimeText.read("PT90S"))
    }

    @Test
    fun `free text reads in German and English, on a recipe's page as in the timers of its steps`() {
        listOf(
            "45 min" to ReadTime(45),
            "45 Minuten" to ReadTime(45),
            "1 Std. 20 Min." to ReadTime(80),
            "1 hour 20 minutes" to ReadTime(80),
            "1:20 h" to ReadTime(80),
            "1,5 Stunden" to ReadTime(90),
            "1 ½ Std." to ReadTime(90),
            "1 1/2 hours" to ReadTime(90),
            "½ Stunde" to ReadTime(30),
            "10–15 Minuten" to ReadTime(10, 15),
            "10-15 min" to ReadTime(10, 15),
            "10 bis 15 Minuten" to ReadTime(10, 15),
            "1–2 Std." to ReadTime(60, 120),
        ).forEach { (text, time) ->
            assertEquals(text, time, TimeText.read(text))
            val timer = DurationDetector.detect(text).single()
            assertEquals(text, time, ReadTime(timer.seconds / 60, timer.upTo?.div(60)))
            assertEquals(text, text, text.substring(timer.start, timer.end))
        }
        // Mealie may store a time as bare minutes, but in a step a bare number is no timer.
        assertEquals(ReadTime(30), TimeText.read("30"))
        assertTrue(DurationDetector.detect("30").isEmpty())
    }

    @Test
    fun `words before a time are kept`() =
        listOf("ca.", "etwa", "approx.", "approximately").forEach { word ->
            assertEquals(ReadTime(30, prefix = word), TimeText.read("$word 30 min"))
        }

    @Test
    fun `half a year is a time, a number that must be a mistake stays as written`() {
        assertEquals(RecipeTime(minutes = 259_200), recipeTime("PT259200M"))
        listOf("99999999999 min", "3000000000", "2147483648 Minuten", "10-99999999999 min", "1 h 99999999999 min").forEach {
            assertEquals(RecipeTime(text = it), recipeTime(it))
        }
    }
}
