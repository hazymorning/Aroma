package app.aroma.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.aroma.core.model.Staple
import app.aroma.data.settings.HomeSection.Ideas
import app.aroma.data.settings.HomeSection.Newest
import app.aroma.data.settings.HomeSection.Pantry
import app.aroma.data.settings.HomeSection.Quick
import app.aroma.data.settings.HomeSection.Shopping
import app.aroma.data.settings.HomeSection.Today
import app.aroma.data.settings.HomeSection.Week
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class SettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy { PreferenceDataStoreFactory.create { folder.newFile("aroma.preferences_pb") } }
    private val settings by lazy { SettingsRepository(store) }

    private fun now() = runBlocking { settings.settings.first() }

    @Test
    fun `without a choice Home shows everything but the shopping list`() {
        assertEquals(setOf(Today, Week, Pantry, Ideas, Quick, Newest), now().homeSections)
    }

    @Test
    fun `a section added since someone chose what Home shows shows for them too`() {
        // As Aroma 1.0 kept the choice: the sections shown.
        runBlocking { store.edit { it[stringSetPreferencesKey("home_sections")] = setOf("Today", "Week", "Ideas") } }
        assertEquals(setOf(Today, Week, Pantry, Ideas), now().homeSections)

        runBlocking { settings.setHomeSection(Quick, shown = true) }
        assertEquals(setOf(Today, Week, Pantry, Ideas, Quick), now().homeSections)

        runBlocking { settings.setHomeSection(Pantry, shown = false) }
        assertEquals(setOf(Today, Week, Ideas, Quick), now().homeSections)
        runBlocking { settings.setHomeSection(Shopping, shown = true) }
        assertEquals(setOf(Today, Week, Shopping, Ideas, Quick), now().homeSections)
    }

    @Test
    fun `what is at hand holds for the day it was said, in its order`() {
        val today = LocalDate.of(2026, 11, 23)
        runBlocking { settings.setPantry(listOf("Zucchini", "Crème fraîche", "Feta"), today) }

        assertEquals(listOf("Zucchini", "Crème fraîche", "Feta"), now().pantryOn(today))
        assertEquals(emptyList<String>(), now().pantryOn(today.plusDays(1)))

        runBlocking { settings.setPantry(emptyList(), today) }
        assertEquals(emptyList<String>(), now().pantryOn(today))
    }

    @Test
    fun `a name is kept on one line, an empty one is forgotten, and deleting all data forgets it`() {
        runBlocking { settings.setName("  Mara\n Berger ") }
        assertEquals("Mara Berger", now().name)

        runBlocking { settings.setName("   ") }
        assertEquals(null, now().name)

        runBlocking {
            settings.setName("Mara")
            settings.forgetData()
        }
        assertEquals(null, now().name)
    }

    @Test
    fun `the staples start as salt, pepper, oil, water and spices, and deleting all data keeps a change`() {
        assertEquals(setOf(Staple.Salt, Staple.Pepper, Staple.Oil, Staple.Water, Staple.Spices), now().staples)
        val today = LocalDate.of(2026, 11, 23)
        runBlocking {
            settings.setStaples(Staple.DEFAULT + Staple.Flour)
            settings.setPantry(listOf("Zucchini"), today)
            settings.forgetData()
        }

        assertEquals(Staple.DEFAULT + Staple.Flour, now().staples)
        assertEquals(emptyList<String>(), now().pantryOn(today))
    }
}
