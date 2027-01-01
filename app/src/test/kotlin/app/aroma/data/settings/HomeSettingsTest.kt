package app.aroma.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
    private val settings = SettingsRepository(store)
    private val hidden = stringSetPreferencesKey("home_sections_hidden")

    @After
    fun close() = scope.cancel()

    private suspend fun home() = settings.settings.first().home

    @Test
    fun `Home as set up before keeps its sections, and the first change stores them in the new way`() =
        runBlocking {
            store.edit { it[hidden] = setOf("Week", "Quick") }
            val before = HomeLayout.legacy(hidden = setOf("Week", "Quick"), shown = null)
            assertEquals(before, home())

            settings.changeHome { it.adding(HomeKind.Saved) }

            assertEquals(before + HomeLayout.standard(HomeKind.Saved), home())
            assertNull(store.data.first()[hidden])
        }

    @Test
    fun `deleting all data keeps Home's sections but those of cookbooks, categories and tags, and empties its lists`() =
        runBlocking {
            settings.changeHome {
                HomeLayout.DEFAULT
                    .adding(HomeKind.Cookbook, "soups")
                    .adding(HomeKind.Shopping, "weekly")
                    .adding(HomeKind.Shopping, "party")
                    .adding(HomeKind.Saved)
                    .changing("saved") { it.copy(title = "Leckereien", order = HomeOrder.Own, arranged = listOf("a", "b")) }
                    .addingList("Für Gäste", listOf("c"))
                    .addingList("Sonntags", listOf("d"))
            }

            settings.forgetData()

            val home = home()
            assertEquals(
                HomeLayout.DEFAULT.map { it.kind } + HomeKind.Shopping + HomeKind.Saved + HomeKind.Pinned + HomeKind.Pinned,
                home.map { it.kind },
            )
            val lists = home.filter { it.kind == HomeKind.Pinned }
            assertEquals(listOf("Für Gäste", "Sonntags"), lists.map { it.title })
            assertEquals(listOf(emptyList<String>(), emptyList()), lists.map { it.arranged })
            assertNull("the current list in place of one deleted", home.single { it.kind == HomeKind.Shopping }.source)
            val saved = home.single { it.kind == HomeKind.Saved }
            assertEquals("Leckereien", saved.title)
            assertEquals(emptyList<String>(), saved.arranged)
        }
}
