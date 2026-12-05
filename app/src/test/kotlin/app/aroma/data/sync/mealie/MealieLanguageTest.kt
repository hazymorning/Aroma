package app.aroma.data.sync.mealie

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class MealieLanguageTest {
    private fun language(vararg tags: String) = mealieLanguage(tags.map(Locale::forLanguageTag))

    @Test
    fun `German as Android names it is German as Mealie names it`() {
        assertEquals("de-DE", language("de"))
        assertEquals("de-DE", language("de-DE"))
        assertEquals("de-DE", language("de-AT"))
        // Android 14 appends regional preferences such as first weekday and temperature unit.
        assertEquals("de-DE", language("de-DE-u-fw-mon-mu-celsius"))
    }

    @Test
    fun `the first language Aroma speaks wins, and English stands in for the rest`() {
        assertEquals("de-DE", language("fr-FR", "de-DE", "en-US"))
        assertEquals("en-US", language("en-GB", "de-DE"))
        assertEquals("en-US", language("fr-FR"))
        assertEquals("en-US", language())
    }
}
