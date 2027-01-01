package app.aroma.screenshots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.scale
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.photo.PhotoRequest
import app.aroma.ui.theme.AromaTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.transformations
import coil3.size.pxOrElse
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import java.io.File
import kotlin.math.roundToInt

data class Look(
    val locale: String,
    val dark: Boolean,
    val fontScale: Float = 1f,
    val width: Int = PHONE_WIDTH,
    val height: Int = PHONE_HEIGHT,
) {
    val isWindow: Boolean get() = width >= height || width >= TABLET_WIDTH
    val qualifiers: String
        get() {
            val orientation = if (width > height) "land" else "port"
            val density = if (minOf(width, height) >= TABLET_WIDTH) "xhdpi" else "xxhdpi"
            return "$locale-w${width}dp-h${height}dp-$orientation-$density"
        }

    fun file(name: String) = "build/outputs/roborazzi/${name}_$this.png"

    override fun toString() =
        "${if (dark) "dark" else "light"}_$locale" +
            (if (fontScale == 1f) "" else "_${(fontScale * 100).roundToInt()}") +
            when {
                width == PHONE_WIDTH && height == PHONE_HEIGHT -> ""
                height == PHONE_HEIGHT -> "_${width}dp"
                else -> "_${width}x${height}dp"
            }

    companion object {
        const val PHONE_WIDTH = 411
        const val PHONE_HEIGHT = 891
        private const val TABLET_WIDTH = 600

        val windows =
            listOf(
                Look("de", dark = false, width = 411, height = 411),
                Look("de", dark = false, width = 891, height = 411),
                Look("de", dark = false, width = 800, height = 1280),
                Look("de", dark = false, width = 1024, height = 768),
                Look("de", dark = false, width = 1280, height = 800),
                Look("de", dark = false, width = 1600, height = 1000),
            )
    }
}

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class InWindows

abstract class ScreenshotTest(protected val look: Look) {
    @get:Rule
    val composeRule = createComposeRule()

    protected val sample = SampleData(look)

    @Before
    fun applyLook() {
        RuntimeEnvironment.setQualifiers(look.qualifiers)
        RuntimeEnvironment.setFontScale(look.fontScale)
    }

    @OptIn(DelicateCoilApi::class)
    @Before
    fun installPhotos() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine =
            FakeImageLoaderEngine
                .Builder()
                .intercept({ it is PhotoRequest }) { chain ->
                    val seed = (chain.request.data as PhotoRequest).photo.id
                    SuccessResult(chain.request.changed(photo(seed)).asImage(), chain.request, DataSource.DISK)
                }.intercept({ it is File }) { chain ->
                    SuccessResult(BitmapFactory.decodeFile((chain.request.data as File).path).asImage(), chain.request, DataSource.DISK)
                }.build()
        SingletonImageLoader.setUnsafe(
            ImageLoader
                .Builder(context)
                .components { add(engine) }
                .coroutineContext(Dispatchers.Unconfined)
                .build(),
        )
    }

    /** The [photo] in the size a request wants for what it does with it. */
    private suspend fun ImageRequest.changed(photo: Bitmap): Bitmap {
        if (transformations.isEmpty()) return photo
        val size = sizeResolver.size()
        val least = minOf(size.width.pxOrElse { photo.width }, size.height.pxOrElse { photo.height })
        val share = least / minOf(photo.width, photo.height).toFloat()
        val small = photo.scale((photo.width * share).roundToInt(), (photo.height * share).roundToInt())
        return transformations.fold(small) { picture, change -> change.transform(picture, size) }
    }

    protected fun show(content: @Composable () -> Unit) =
        composeRule.setContent {
            AromaTheme(darkTheme = look.dark) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
        }

    protected fun shoot(name: String, interact: () -> Unit = {}, content: @Composable () -> Unit) {
        show(content)
        composeRule.waitForIdle()
        interact()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage(look.file(name))
        assertTapsAreNamed(name)
    }

    protected fun shootFrames(vararg millis: Long, capture: (Long) -> Unit) {
        var shown = 0L
        for (at in millis) {
            composeRule.mainClock.advanceTimeBy(at - shown)
            capture(at)
            shown = at
        }
    }

    private fun assertTapsAreNamed(name: String) {
        val unnamed =
            composeRule
                .onAllNodes(hasClickAction())
                .fetchSemanticsNodes(atLeastOneRootRequired = false)
                .filterNot { it.config.isNamed() }
                .map { node -> "${node.boundsInRoot} ${node.config}" }
        assertTrue("$name: taps without a name for TalkBack:\n" + unnamed.joinToString("\n"), unnamed.isEmpty())
    }

    /** TalkBack reads a link with the text around it, and a field by its hint. */
    private fun SemanticsConfiguration.isNamed(): Boolean =
        when {
            any { (key, _) -> key.name == "LinkTestMarker" } -> {
                true
            }

            SemanticsProperties.EditableText in this -> {
                !getOrNull(SemanticsProperties.HintText).isNullOrBlank()
            }

            else -> {
                val words = getOrNull(SemanticsProperties.Text).orEmpty() + getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                words.any { it.isNotBlank() }
            }
        }
}
