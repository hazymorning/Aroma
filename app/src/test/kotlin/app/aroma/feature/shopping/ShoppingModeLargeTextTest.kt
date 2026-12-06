package app.aroma.feature.shopping

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.espresso.IdlingPolicies
import androidx.test.espresso.IdlingPolicy
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.ShoppingListInfo
import app.aroma.onNodeWithWords
import app.aroma.ui.theme.AromaTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.TimeUnit

/** At 200 % font on 360 dp, the list menu and shopping mode settle instead of oscillating; needs NATIVE graphics. */
@RunWith(RobolectricTestRunner::class)
class ShoppingModeLargeTextTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var idling: IdlingPolicy

    /** Fails a never-idle page within seconds instead of after Compose's one-minute timeout. */
    @Before
    fun waitSeconds() {
        idling = IdlingPolicies.getMasterIdlingPolicy()
        IdlingPolicies.setMasterPolicyTimeout(IDLE_SECONDS, TimeUnit.SECONDS)
    }

    @After
    fun waitAsBefore() = IdlingPolicies.setMasterPolicyTimeout(idling.idleTimeout, idling.idleTimeoutUnit)

    @Test
    fun `the menu comes to rest in German`() = openMenu("de", more = "Weitere Optionen", choice = "Alles abhaken")

    @Test
    fun `the menu comes to rest in English`() = openMenu("en", more = "More options", choice = "Check off")

    @Test
    fun `shopping mode comes to rest in German`() = shop("de", basket = "0 von 3 im Korb")

    @Test
    fun `shopping mode comes to rest in English`() = shop("en", basket = "0 of 3 in the basket")

    private fun openMenu(locale: String, more: String, choice: String) {
        var checkedAll = false
        RuntimeEnvironment.setQualifiers("$locale-w360dp-h800dp-xxhdpi")
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            AromaTheme(darkTheme = false) {
                ShoppingScreen(
                    state = ShoppingUiState(lists = listOf(ShoppingListInfo(LIST.id, LIST.name)), list = LIST, isLoading = false),
                    actions = ShoppingActions(onCheckAll = { checkedAll = true }),
                )
            }
        }
        compose.onNodeWithContentDescription(more).performClick()
        // Lookups wait for idle first; the row is ellipsized, so match a substring.
        compose.onNodeWithWords(choice, substring = true).performClick()
        compose.waitForIdle()
        assertTrue(checkedAll)
    }

    private fun shop(locale: String, basket: String) {
        RuntimeEnvironment.setQualifiers("$locale-w360dp-h800dp-xxhdpi")
        RuntimeEnvironment.setFontScale(2f)
        compose.setContent {
            AromaTheme(darkTheme = false) {
                ShoppingModeScreen(
                    state = ShoppingUiState(lists = listOf(ShoppingListInfo(LIST.id, LIST.name)), list = LIST, isLoading = false),
                    onToggle = {},
                    onClose = {},
                )
            }
        }
        compose.onNodeWithWords(basket).assertExists()
    }

    private companion object {
        const val IDLE_SECONDS = 5L

        fun item(id: Int, note: String, checked: Boolean = false) =
            ShoppingItem(id.toString(), "list", note = note, checked = checked, position = id)

        val LIST =
            ShoppingList(
                id = "list",
                name = "Wocheneinkauf",
                items = listOf(item(1, "2 Avocados"), item(2, "300 ml Milch"), item(3, "6 Eier"), item(4, "Küchenrolle", checked = true)),
            )
    }
}
