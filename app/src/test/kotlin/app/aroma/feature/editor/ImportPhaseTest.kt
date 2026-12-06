package app.aroma.feature.editor

import app.aroma.data.importer.ImportStep
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportPhaseTest {
    @Test
    fun `a post read with AI and translated shows each of its steps once, in Aroma's words`() {
        val steps =
            listOf(
                ImportStep.ReadingPost,
                ImportStep.ReadingRecipe,
                ImportStep.Translating,
                ImportStep.AddingPhoto,
                ImportStep.Saving,
            )
        assertEquals(
            listOf(ImportPhase.Post, ImportPhase.Reading, ImportPhase.Translating, ImportPhase.Photo, ImportPhase.Saving),
            progressOf(steps),
        )
    }

    @Test
    fun `photos read by the AI are a step of their own`() {
        assertEquals(listOf(ImportPhase.Photos, ImportPhase.Saving), progressOf(listOf(ImportStep.ReadingPhotos, ImportStep.Saving)))
    }

    @Test
    fun `steps of one kind in a row make one line`() {
        val steps =
            listOf(
                ImportStep.LoadingPage,
                ImportStep.LoadingPage,
                ImportStep.ReadingRecipe,
                ImportStep.ReadingRecipe,
                ImportStep.AddingPhoto,
            )
        assertEquals(listOf(ImportPhase.Page, ImportPhase.Reading, ImportPhase.Photo), progressOf(steps))
    }

    @Test
    fun `every step has its words, while it runs and once it is done`() {
        ImportStep.entries.forEach { step ->
            val phase = step.phase()
            assert(phase.running != phase.done) { "$step says the same running and done" }
        }
    }
}
