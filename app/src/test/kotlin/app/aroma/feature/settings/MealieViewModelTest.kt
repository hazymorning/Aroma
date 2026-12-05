package app.aroma.feature.settings

import androidx.lifecycle.viewModelScope
import app.aroma.data.AromaError
import app.aroma.data.sync.AfterDisconnect
import app.aroma.testing.FakeMealie
import app.aroma.testing.ScreenTest
import app.aroma.testing.TestApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Connecting Aroma with Mealie from its page: the address, the sign-in, and leaving again. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class)
class MealieViewModelTest {
    @get:Rule
    val app = ScreenTest()

    private val mealie = FakeMealie()
    private val screen = CoroutineScope(Dispatchers.Main)
    private val opened = mutableListOf<MealieViewModel>()

    @After
    fun tearDown() {
        opened.forEach { it.viewModelScope.cancel() }
        screen.cancel()
        mealie.close()
    }

    private fun open(): MealieViewModel =
        MealieViewModel(app.container.sync, app.container.serverImports).also {
            opened += it
            it.state.launchIn(screen)
        }

    @Test
    fun `the address leads to Mealie, a wrong password says so, and the right one connects`() {
        val vm = open()
        vm.setAddress(mealie.url)
        vm.find()
        app.until { vm.state.value.server != null }
        assertEquals(
            mealie.url,
            vm.state.value.server!!
                .address,
        )

        vm.setUsername(mealie.email)
        vm.connect("not the password")
        app.until { !vm.state.value.working }
        assertTrue(vm.state.value.error is AromaError.InvalidCredentials)

        vm.connect(mealie.password)
        app.until { vm.state.value.status.account != null && !vm.state.value.working }
        val account = vm.state.value.status.account!!
        assertEquals(mealie.url, account.address)
        assertNull(vm.state.value.error)
        assertTrue("Mealie reads links the phone cannot, unless the user says otherwise", vm.state.value.reading.links)
        vm.setReadLinks(false)
        app.until { !vm.state.value.reading.links }

        vm.disconnect(AfterDisconnect.KeepData)
        app.until { vm.state.value.status.account == null && !vm.state.value.working }
        assertTrue(
            "the token Aroma made is revoked",
            mealie.requests.any {
                it.method == "DELETE" &&
                    it.path.startsWith("/api/users/api-tokens/")
            },
        )
    }

    @Test
    fun `a token made in Mealie connects, and an address without Mealie says so`() {
        val vm = open()
        vm.setAddress("${mealie.url}/no-mealie-here")
        vm.find()
        app.until { !vm.state.value.working }
        assertTrue(vm.state.value.error is AromaError.NotMealie)

        vm.setAddress(mealie.url)
        vm.find()
        app.until { vm.state.value.server != null }
        vm.toggleToken()
        vm.connectWithToken(mealie.token())
        app.until { vm.state.value.status.account != null }
        assertEquals(
            "Change Me",
            vm.state.value.status.account!!
                .user,
        )
    }
}
