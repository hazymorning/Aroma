package app.aroma.feature.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class ImportPhaseTest {
    @Test
    fun `a post read with AI shows each of its steps once, in Aroma's words`() {
        val steps =
            listOf(
                ImportStep.ReadingPost,
                ImportStep.Waiting,
                ImportStep.Server("Lese Quelle mit KI..."),
                ImportStep.Server("Rezept erstellen..."),
                ImportStep.Server("Adding step details..."),
                ImportStep.Server("Rezept organisieren..."),
                ImportStep.AddingPhoto,
            )
        assertEquals(
            listOf(
                ImportPhase.Post,
                ImportPhase.Reading,
                ImportPhase.Composing,
                ImportPhase.Linking,
                ImportPhase.Filing,
                ImportPhase.Photo,
            ),
            progressOf(steps),
        )
    }

    @Test
    fun `waiting is the step under way only until the next one comes`() {
        assertEquals(listOf(ImportPhase.Post, ImportPhase.Waiting), progressOf(listOf(ImportStep.ReadingPost, ImportStep.Waiting)))
        assertEquals(
            listOf(ImportPhase.Composing, ImportPhase.Saving),
            progressOf(listOf(ImportStep.Server("Creating recipe..."), ImportStep.StillWorking, ImportStep.Saving)),
        )
    }

    @Test
    fun `steps of one kind in a row make one line, and words Aroma does not know none`() {
        val steps =
            listOf(
                ImportStep.Server("Webseite wird abgerufen..."),
                ImportStep.Server("Entpacken von Rezeptdaten..."),
                ImportStep.Server("Lese Quelle mit KI..."),
                ImportStep.Server("Rezept wird gewürzt..."),
                ImportStep.Server("Bild wird heruntergeladen..."),
                ImportStep.AddingPhoto,
            )
        assertEquals(listOf(ImportPhase.Page, ImportPhase.Reading, ImportPhase.Photo), progressOf(steps))
    }
}
