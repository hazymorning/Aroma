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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.aroma.ui.DataScope
import app.aroma.ui.navigation.AromaNavHost
import app.aroma.ui.navigation.LaunchRequest
import app.aroma.ui.navigation.Shortcut
import app.aroma.ui.navigation.Tab
import app.aroma.ui.theme.AromaActivityTheme
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val launch = MutableStateFlow<LaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = appContainer
        // The first page shows the data, so wait for the 1.1 migration and the settings.
        splash.setKeepOnScreenCondition { !container.isReady.value || container.appSettings.value == null }
        // Fade into the first page without scaling the icon.
        splash.setOnExitAnimationListener { screen ->
            screen.view
                .animate()
                .alpha(0f)
                .setDuration(Motion.PAGE.toLong())
                .setInterpolator { Motion.Decelerate.transform(it) }
                .withEndAction { screen.remove() }
                .start()
        }
        if (savedInstanceState == null) launch.value = LaunchRequest.from(intent)
        // AppCompat has loaded the locale by now, including one chosen before Aroma kept its own copy.
        lifecycleScope.launch { container.settings.keepLanguage() }
        lifecycleScope.launch { Shortcut.publish(this@MainActivity) }
        container.updates.checkAtStart {
            container.settings.settings
                .first()
                .checkUpdatesAtStart
        }

        setContent {
            // On the main thread: these come from background work and bring up pages, which only it may build.
            val main = Dispatchers.Main.immediate
            val settings = container.appSettings.collectAsStateWithLifecycle(context = main).value ?: return@setContent
            val ready by container.isReady.collectAsStateWithLifecycle(context = main)
            val generation by container.dataGeneration.collectAsStateWithLifecycle(context = main)
            val pendingLaunch by launch.collectAsStateWithLifecycle()
            AromaActivityTheme(settings) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (ready) {
                        // Recreate every page when all data is deleted so none of it stays on screen.
                        key(generation) {
                            DataScope(generation) {
                                AromaNavHost(launch = pendingLaunch, onLaunchConsume = { launch.value = null })
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Esc goes back, as in a desktop app: out of a mode, a page or what is open on it. Left to Android, it would
     * turn into Back and close Aroma on its first page; taken here, it does nothing where there is no way back.
     */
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

    /** Ctrl with F searches, with N adds a recipe, and with 1 to 4 opens a tab. */
    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (!event.isCtrlPressed) return super.onKeyShortcut(keyCode, event)
        val request =
            when (keyCode) {
                KeyEvent.KEYCODE_F -> LaunchRequest.Search
                KeyEvent.KEYCODE_N -> LaunchRequest.AddRecipe
                in TAB_KEYS -> LaunchRequest.ShowTab(Tab.entries[TAB_KEYS.indexOf(keyCode)])
                else -> return super.onKeyShortcut(keyCode, event)
            }
        launch.value = request
        return true
    }

    /** Lists the keys in Android's overview of shortcuts, with those of cook mode. */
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
        LaunchRequest.from(intent)?.let { launch.value = it }
    }

    private companion object {
        /** Ctrl with 1 to 4 opens the tabs in their order. */
        val TAB_KEYS = listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)
    }
}
