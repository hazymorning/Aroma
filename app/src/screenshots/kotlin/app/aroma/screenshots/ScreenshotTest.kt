package app.aroma.screenshots

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.photo.PhotoRequest
import app.aroma.ui.theme.AromaTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.SuccessResult
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.roundToInt

/** Screenshot variant: locale, theme, font scale and window size in dp. */
data class Look(
    val locale: String,
    val dark: Boolean,
    val fontScale: Float = 1f,
    val width: Int = PHONE_WIDTH,
    val height: Int = PHONE_HEIGHT,
) {
    val suffix =
        "${if (dark) "dark" else "light"}_$locale" +
            (if (fontScale == 1f) "" else "_${(fontScale * 100).roundToInt()}") +
            when {
                width == PHONE_WIDTH && height == PHONE_HEIGHT -> ""
                height == PHONE_HEIGHT -> "_${width}dp"
                else -> "_${width}x${height}dp"
            }

    /** A window wider than a phone held upright, rendered only for the screens that change there. */
    val isWindow: Boolean get() = width > height || width >= TABLET_WIDTH

    /** Robolectric qualifiers for this window; large windows render at 2x, so their images stay a reviewable size. */
    val qualifiers: String
        get() {
            val orientation = if (width > height) "land" else "port"
            val density = if (minOf(width, height) >= TABLET_WIDTH) "xhdpi" else "xxhdpi"
            return "$locale-w${width}dp-h${height}dp-$orientation-$density"
        }

    override fun toString() = suffix

    companion object {
        /** A typical phone window, in dp. */
        const val PHONE_WIDTH = 411
        const val PHONE_HEIGHT = 891

        /** Where Material's medium windows begin. */
        private const val TABLET_WIDTH = 600

        /** The windows Aroma lays out differently from a phone held upright, in German and light. */
        val windows =
            listOf(
                Look("de", dark = false, width = 891, height = 411),
                Look("de", dark = false, width = 800, height = 1280),
                Look("de", dark = false, width = 1024, height = 768),
                Look("de", dark = false, width = 1280, height = 800),
                Look("de", dark = false, width = 1600, height = 1000),
            )
    }
}

/** Marks a screenshot test that also renders in the larger [Look.windows]. */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class InWindows

/** Base for screen screenshots; stored recipe photos render as seeded gradients ([photo]) so runs match. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(DelicateCoilApi::class)
    @Before
    fun installPhotos() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine =
            FakeImageLoaderEngine
                .Builder()
                .intercept({ it is PhotoRequest }) { chain ->
                    val seed = (chain.request.data as PhotoRequest).photo.id
                    SuccessResult(photo(seed).asImage(), chain.request, DataSource.DISK)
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

    /** Renders [content] in [look]'s theme to build/outputs/roborazzi/[name].png after [interact]. */
    protected fun snapshot(name: String, look: Look, interact: () -> Unit = {}, content: @Composable () -> Unit) {
        composeRule.setContent {
            AromaTheme(darkTheme = look.dark) { Surface(color = MaterialTheme.colorScheme.background) { content() } }
        }
        composeRule.waitForIdle()
        interact()
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
        assertTapsAreNamed(name)
    }

    /** Every clickable node needs text or a content description, or TalkBack reads "unnamed button". */
    private fun assertTapsAreNamed(name: String) {
        val unnamed =
            composeRule
                .onAllNodes(hasClickAction())
                .fetchSemanticsNodes(atLeastOneRootRequired = false)
                .filter { node ->
                    val config = node.config
                    // TalkBack reads a link within its surrounding text.
                    if (config.any { (key, _) -> key.name == "LinkTestMarker" }) return@filter false
                    val words = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
                    val description = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().joinToString("")
                    words.isBlank() && description.isBlank() && !config.contains(SemanticsProperties.EditableText)
                }.map { node -> "${node.boundsInRoot} ${node.config}" }
        assertTrue("$name: taps without a name for TalkBack:\n" + unnamed.joinToString("\n"), unnamed.isEmpty())
    }
}
