package app.aroma

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import app.aroma.data.attempt
import app.aroma.feature.welcome.Welcome
import app.aroma.ui.navigation.AromaNavHost
import app.aroma.ui.navigation.Tab
import app.aroma.ui.theme.AromaActivityTheme
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val launches = Channel<LaunchRequest>(Channel.BUFFERED)
    private val openedFor = launches.receiveAsFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = appContainer
        splash.setKeepOnScreenCondition { !container.isReady.value || container.appSettings.value == null }
        splash.setOnExitAnimationListener { screen ->
            screen.view
                .animate()
                .alpha(0f)
                .setDuration(Motion.PAGE.toLong())
                .setInterpolator { Motion.Decelerate.transform(it) }
                .withEndAction { screen.remove() }
                .start()
        }
        if (savedInstanceState == null) open(intent)
        lifecycleScope.launch { attempt { container.settings.keepLanguage() } }
        lifecycleScope.launch { Shortcut.publish(this@MainActivity) }
        container.updates.checkAtStart {
            container.settings.settings
                .first()
                .checkUpdatesAtStart
        }

        setContent {
            val settings = container.appSettings.collectAsStateWithLifecycle().value ?: return@setContent
            val ready by container.isReady.collectAsStateWithLifecycle()
            val generation by container.dataGeneration.collectAsStateWithLifecycle()
            AromaActivityTheme(settings) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (ready) {
                        val welcomes = container.welcomes.collectAsStateWithLifecycle().value == true
                        key(generation) {
                            CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) {
                                if (!welcomes) AromaNavHost(openedFor)
                            }
                        }
                        Welcome(
                            visible = welcomes,
                            onBegin = container::begin,
                            onRestore = {
                                container.begin()
                                launches.trySend(LaunchRequest.Backup)
                            },
                        )
                    }
                }
            }
        }
    }

    /** Esc closes what is open or goes back a page, but never closes Aroma. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyDown(keyCode, event)
        event.startTracking()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyUp(keyCode, event)
        if (event.isTracking && !event.isCanceled && onBackPressedDispatcher.hasEnabledCallbacks()) onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (!event.isCtrlPressed) return super.onKeyShortcut(keyCode, event)
        val request =
            when (keyCode) {
                KeyEvent.KEYCODE_F -> LaunchRequest.Search
                KeyEvent.KEYCODE_N -> LaunchRequest.AddRecipe
                in TAB_KEYS -> LaunchRequest.ShowTab(Tab.entries[TAB_KEYS.indexOf(keyCode)])
                else -> return super.onKeyShortcut(keyCode, event)
            }
        appContainer.begin()
        launches.trySend(request)
        return true
    }

    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val ctrl = KeyEvent.META_CTRL_ON
        data +=
            KeyboardShortcutGroup(
                getString(R.string.app_name),
                listOf(
                    KeyboardShortcutInfo(getString(R.string.search_recipes_hint), KeyEvent.KEYCODE_F, ctrl),
                    KeyboardShortcutInfo(getString(R.string.recipes_add), KeyEvent.KEYCODE_N, ctrl),
                ) + Tab.entries.mapIndexed { index, tab -> KeyboardShortcutInfo(getString(tab.label), TAB_KEYS[index], ctrl) },
            )
        val alt = KeyEvent.META_ALT_ON
        data +=
            KeyboardShortcutGroup(
                getString(R.string.shortcuts_lists),
                listOf(
                    KeyboardShortcutInfo(getString(R.string.action_move_up), KeyEvent.KEYCODE_DPAD_UP, alt),
                    KeyboardShortcutInfo(getString(R.string.action_move_down), KeyEvent.KEYCODE_DPAD_DOWN, alt),
                    KeyboardShortcutInfo(getString(R.string.shopping_edit_item), KeyEvent.KEYCODE_F2, 0),
                    KeyboardShortcutInfo(getString(R.string.action_delete), KeyEvent.KEYCODE_FORWARD_DEL, 0),
                ),
            )
        data +=
            KeyboardShortcutGroup(
                getString(R.string.shortcuts_cook),
                listOf(
                    KeyboardShortcutInfo(getString(R.string.cook_next), KeyEvent.KEYCODE_DPAD_RIGHT, 0),
                    KeyboardShortcutInfo(getString(R.string.cook_next), KeyEvent.KEYCODE_SPACE, 0),
                    KeyboardShortcutInfo(getString(R.string.cook_previous), KeyEvent.KEYCODE_DPAD_LEFT, 0),
                    KeyboardShortcutInfo(getString(R.string.cook_close), KeyEvent.KEYCODE_ESCAPE, 0),
                ),
            )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent)
    }

    private fun open(intent: Intent) {
        val request = LaunchRequest.from(intent) ?: return
        appContainer.begin()
        launches.trySend(request)
    }

    private companion object {
        val TAB_KEYS = listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)
    }
}
