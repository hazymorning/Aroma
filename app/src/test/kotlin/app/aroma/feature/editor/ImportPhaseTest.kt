package app.aroma.feature.editor

import app.aroma.data.importer.ImportStep
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportPhaseTest {
    @Test
    fun `a post read with AI shows each of its steps once, in Aroma's words`() {
        val steps =
            listOf(
                ImportStep.ReadingPost,
                ImportStep.Waiting,
                ImportStep.ReadingRecipe,
                ImportStep.Composing,
                ImportStep.Linking,
                ImportStep.Organizing,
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
            progressOf(listOf(ImportStep.Composing, ImportStep.StillWorking, ImportStep.Saving)),
        )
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
}
