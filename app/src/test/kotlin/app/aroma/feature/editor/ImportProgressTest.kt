package app.aroma.feature.editor

import app.aroma.data.importer.ImportRequest
import app.aroma.data.importer.ImportStep
import org.junit.Assert.assertEquals
import org.junit.Test

class ImportProgressTest {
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
        val job = steps.fold(ImportJob(ImportRequest(url = ""), startedAt = 0)) { job, step -> job.next(step) }
        assertEquals(listOf(ImportStep.LoadingPage, ImportStep.ReadingRecipe, ImportStep.AddingPhoto), job.steps)
    }

    @Test
    fun `every step has words of its own, while it runs and once it is done`() {
        ImportStep.entries.forEach { step ->
            assert(step.labels.running != step.labels.done) { "$step says the same running and done" }
        }
        val running = ImportStep.entries.map { it.labels.running }
        assertEquals(running.size, running.distinct().size)
    }
}
