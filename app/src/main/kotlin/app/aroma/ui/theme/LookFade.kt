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

@Stable
internal class LookFade {
    private var picture by mutableStateOf<ImageBitmap?>(null)
    private val shown = Animatable(0f)
    private var origin = Offset.Zero

    suspend fun cover(window: Window): Boolean {
        val bitmap = window.picture() ?: return false
        shown.snapTo(1f)
        picture = bitmap.asImageBitmap()
        return true
    }

    suspend fun dissolve() {
        shown.animateTo(0f, Motion.state())
        picture = null
    }

    fun Modifier.overlay(): Modifier =
        onPlaced { origin = it.positionInWindow() }
            .drawWithContent {
                drawContent()
                val image = picture ?: return@drawWithContent
                val alpha = shown.value
                if (alpha > 0f) drawImage(image, topLeft = -origin, alpha = alpha)
            }
}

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
                copied.resume(null)
            }
        }
    }
}

private const val PICTURE_TIMEOUT = 200L
