package app.aroma.ui.components

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** True when system animations are off, e.g. by "Remove animations". */
@Composable
fun reducedMotion(): Boolean = systemAnimationScale() == 0f

/** System animator duration scale; Compose applies it itself, but Coil's crossfade needs it passed. */
@Composable
internal fun systemAnimationScale(): Float {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
}
