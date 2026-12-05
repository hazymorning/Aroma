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
        // The first page shows the data, so wait for the 1.1 migration and the settings.
        splash.setKeepOnScreenCondition { !container.isReady.value || container.appSettings.value == null }
        // Fade into the first page without scaling the icon.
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
        // AppCompat has loaded the locale by now, including one chosen before Aroma kept its own copy.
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        LaunchRequest.from(intent)?.let { launch.value = it }
    }

    private companion object {
        /** Matches Motion.Decelerate's x2 for the splash fade, which runs outside Compose. */
        const val DECELERATE_X2 = 0.2f
    }
}
