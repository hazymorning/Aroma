package app.aroma.feature.recipes

import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import app.aroma.core.model.FilingChoice
import app.aroma.testing.LocalData
import app.aroma.testing.until
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CookbookEditorTest {
    @Test
    fun `two taps on save make one cookbook`() {
        LocalData().use { local ->
            val editor = CookbookEditorViewModel(local.cookbooks, local.organizers, id = null)
            editor.viewModelScope.launch { editor.state.collect {} }
            repeat(2) { editor.save("Suppen", "", FilingChoice()) }
            until { editor.state.value.isDone }

            val cookbooks = runBlocking { local.database.withTransaction { local.database.cookbooks().all() } }
            assertEquals(listOf("Suppen"), cookbooks.map { it.name })
        }
    }
}
