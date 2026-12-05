package app.aroma.ui.theme

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Cross-fades a theme change by laying a screenshot of the old look over the app and fading it out.
 * Without a screenshot the look switches at once.
 */
@Stable
internal class LookFade {
    private var picture by mutableStateOf<ImageBitmap?>(null)
    private val shown = Animatable(0f)
    private var origin = Offset.Zero

    /** Lays a screenshot of [window] over the app; false if none could be taken. */
    suspend fun cover(window: Window): Boolean {
        val bitmap = window.picture() ?: return false
        shown.snapTo(1f)
        picture = bitmap.asImageBitmap()
        return true
    }

    /** Call once the new look is in place. */
    suspend fun dissolve() {
        shown.animateTo(0f, Motion.state())
        picture = null
    }

    /** Offset by the position in the window, since the screenshot covers the whole window. */
    fun Modifier.overlay(): Modifier =
        onPlaced { origin = it.positionInWindow() }
            .drawWithContent {
                drawContent()
                val image = picture ?: return@drawWithContent
                val alpha = shown.value
                if (alpha > 0f) drawImage(image, topLeft = -origin, alpha = alpha)
            }
}

/** Null if PixelCopy fails or misses [PICTURE_TIMEOUT]. */
private suspend fun Window.picture(): Bitmap? {
    val view = decorView
    if (view.width <= 0 || view.height <= 0) return null
    val bitmap = createBitmap(view.width, view.height)
    return withTimeoutOrNull(PICTURE_TIMEOUT) {
        suspendCancellableCoroutine { copied ->
            try {
                PixelCopy.request(
                    this@picture,
                    bitmap,
                    { result -> if (copied.isActive) copied.resume(bitmap.takeIf { result == PixelCopy.SUCCESS }) },
                    Handler(Looper.getMainLooper()),
                )
            } catch (_: IllegalArgumentException) {
                // Thrown for a window without a surface.
                copied.resume(null)
            }
        }
    }
}

/** In ms; a copy usually takes a frame or two. */
private const val PICTURE_TIMEOUT = 200L
