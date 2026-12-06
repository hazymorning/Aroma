package app.aroma.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DataScopeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a screen's view model ends with the data it was made for, as all of it is deleted`() {
        var generation by mutableIntStateOf(0)
        var shown by mutableStateOf(true)
        val made = linkedSetOf<Probe>()
        compose.setContent {
            if (shown) {
                key(generation) {
                    DataScope(generation) {
                        NavHost(rememberNavController(), startDestination = "home") {
                            composable("home") { made += viewModel { Probe() } }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val first = made.single()
        assertFalse(first.cleared)

        generation++
        compose.waitForIdle()
        assertTrue(first.cleared)
        assertEquals(2, made.size)
        val second = made.last()
        assertFalse(second.cleared)

        shown = false
        compose.waitForIdle()
        assertTrue(second.cleared)
    }

    class Probe : ViewModel() {
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }
}
