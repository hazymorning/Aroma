package app.aroma

import android.content.Intent
import android.os.Bundle
import android.view.animation.PathInterpolator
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
import app.aroma.ui.theme.AromaActivityTheme
import app.aroma.ui.theme.Motion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val launch = MutableStateFlow<LaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = (application as AromaApplication).container
        // The first page shows the phone's data, so it waits until what Aroma 1.1 kept is brought over.
        splash.setKeepOnScreenCondition { !container.isReady.value || container.appSettings.value == null }
        // The splash fades into the first page, on the page's own paper. Its mark stays as it is and never grows.
        splash.setOnExitAnimationListener { screen ->
            screen.view
                .animate()
                .alpha(0f)
                .setDuration(Motion.PAGE.toLong())
                .setInterpolator(PathInterpolator(0f, 0f, DECELERATE_X2, 1f))
                .withEndAction { screen.remove() }
                .start()
        }
        if (savedInstanceState == null) launch.value = LaunchRequest.from(intent)
        // AppCompat has read the language chosen by now, also one chosen before Aroma kept it itself.
        lifecycleScope.launch { container.settings.keepLanguage() }
        Shortcut.publish(this)
        container.updates.checkAtStart {
            container.settings.settings
                .first()
                .checkUpdatesAtStart
        }

        setContent {
            val settings = container.appSettings.collectAsStateWithLifecycle().value ?: return@setContent
            val ready by container.isReady.collectAsStateWithLifecycle()
            val generation by container.dataGeneration.collectAsStateWithLifecycle()
            val pendingLaunch by launch.collectAsStateWithLifecycle()
            AromaActivityTheme(settings) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    if (ready) {
                        // Deleting all data starts every page over at once, so nothing of it stays on screen.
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        LaunchRequest.from(intent)?.let { launch.value = it }
    }

    private companion object {
        /** Motion.Decelerate's second control point, for the splash's fade outside Compose. */
        const val DECELERATE_X2 = 0.2f
    }
}
