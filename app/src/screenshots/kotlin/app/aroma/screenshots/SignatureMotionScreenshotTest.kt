package app.aroma.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.AromaSignature
import app.aroma.ui.theme.AromaTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The settings signature at the size the emblem was drawn at, frame by frame as its name is written. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SignatureMotionScreenshotTest(private val look: Look) : ScreenshotTest() {
    @Before
    fun applyLook() {
        RuntimeEnvironment.setQualifiers("${look.locale}-w${look.width}dp-h${Look.PHONE_HEIGHT}dp-xxhdpi")
    }

    @Test
    fun signatureWritten() {
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            AromaTheme(darkTheme = look.dark) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                        AromaSignature(emblemSize = 300.dp, onClick = {}, onClickLabel = "GitHub")
                    }
                }
            }
        }
        var shown = 0L
        FRAMES.forEach { at ->
            composeRule.mainClock.advanceTimeBy(at - shown)
            shown = at
            composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/signature_${at}_$look.png")
        }
    }

    private companion object {
        /** Milliseconds after the signature came into view. */
        val FRAMES = listOf(100L, 300L, 500L, 700L, 1200L)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("de", dark = false), Look("de", dark = true))
    }
}
