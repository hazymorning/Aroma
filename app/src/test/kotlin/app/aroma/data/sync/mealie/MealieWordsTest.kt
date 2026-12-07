package app.aroma.data.sync.mealie

import app.aroma.data.AromaError
import app.aroma.data.AromaError.AiFailed
import app.aroma.data.AromaError.ImportFailed.Reason
import app.aroma.data.importer.ImportStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MealieWordsTest {
    @Test
    fun `a step is told by Mealie's words in English and German, in every version of them`() {
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Creating recipe..."))
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Rezept erstellen..."))
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Rezept wird erstellt..."))
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Adding step details..."))
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Schrittdetails werden ergänzt..."))
        assertEquals(ImportStep.ReadingPhotos, MealieWords.step("Lese Bilder mit KI..."))
        assertEquals(ImportStep.ReadingRecipe, MealieWords.step("Rezept wird strukturiert..."))
    }

    @Test
    fun `the words count without their case, the dots at the end or the spaces around`() {
        assertEquals(ImportStep.Translating, MealieWords.step(" rezept wird übersetzt… "))
        assertEquals(ImportStep.LoadingPage, MealieWords.step("Fetching webpage"))
    }

    @Test
    fun `words Aroma has not seen tell nothing`() {
        assertNull(MealieWords.step("Rezept wird gewürzt..."))
        assertNull(MealieWords.error("Das Kochbuch ist voll"))
    }

    @Test
    fun `an error is told by Mealie's words, in either form of address`() {
        assertEquals(
            AiFailed.Reason.Limit,
            aiReason(MealieWords.error("The AI provider is rate limiting requests. Please wait a moment and try again")),
        )
        assertEquals(
            AiFailed.Reason.Busy,
            aiReason(MealieWords.error("Der KI-Provider konnte die Anfrage nicht abschließen. Bitte versuchen Sie es erneut")),
        )
        assertEquals(Reason.NoRecipe, importReason(MealieWords.error("Der KI-Anbieter hat kein Rezept zurückgegeben")))
        assertEquals(
            Reason.VideoUnavailable,
            importReason(MealieWords.error("Unable to download the video. It may be private, removed, or from an unsupported site")),
        )
        assertTrue(MealieWords.error("Beim Erstellen des Rezepts ist etwas schiefgelaufen. Bitte versuche es erneut") is AromaError.Unknown)
    }

    private fun aiReason(error: AromaError?) = (error as? AiFailed)?.reason

    private fun importReason(error: AromaError?) = (error as? AromaError.ImportFailed)?.reason
}
