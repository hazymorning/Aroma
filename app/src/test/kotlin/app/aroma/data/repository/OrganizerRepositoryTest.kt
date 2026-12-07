package app.aroma.data.repository

import app.aroma.core.model.FilingChoice
import app.aroma.core.model.OrganizerKind
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeQuery
import app.aroma.testing.LocalData
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Categories and tags made, and renamed onto one another, with the cookbooks and search that name them. */
@RunWith(RobolectricTestRunner::class)
class OrganizerRepositoryTest {
    private val data = LocalData()
    private val organizers = data.organizers

    @After
    fun tearDown() = data.close()

    private suspend fun names(query: RecipeQuery) = data.recipes.read(query).map { it.name }

    @Test
    fun `a tag renamed to one there is goes into it, and its cookbook keeps its recipes`() =
        runBlocking {
            val quick = checkNotNull(organizers.create(OrganizerKind.Tag, "Schnell"))
            val fast = checkNotNull(organizers.create(OrganizerKind.Tag, "Fix"))
            data.recipes.add(Recipe(id = "", name = "Chili", tags = listOf(fast)))
            val book = data.cookbooks.create("Fix gemacht", "", FilingChoice(tagIds = listOf(fast.id)))

            organizers.rename(fast.id, "schnell")

            assertEquals(
                listOf("Schnell"),
                organizers
                    .organizers()
                    .first()
                    .tags
                    .map { it.name },
            )
            assertEquals(FilingChoice(tagIds = listOf(quick.id)), FilingChoice.of(checkNotNull(data.cookbooks.get(book)).rule))
            assertEquals(listOf("Chili"), names(RecipeQuery(cookbook = book)))
            assertEquals(listOf("Chili"), names(RecipeQuery(search = "Schnell")))
        }

    @Test
    fun `a blank name makes no organizer`() =
        runBlocking {
            assertNull(organizers.create(OrganizerKind.Category, " "))
            assertEquals(
                emptyList<String>(),
                organizers
                    .organizers()
                    .first()
                    .categories
                    .map { it.name },
            )
        }
}
