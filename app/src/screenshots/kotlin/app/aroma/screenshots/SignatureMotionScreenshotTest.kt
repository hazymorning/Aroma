package app.aroma.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.aroma.ui.components.AromaSignature
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner

@RunWith(ParameterizedRobolectricTestRunner::class)
class SignatureMotionScreenshotTest(look: Look) : ScreenshotTest(look) {
    @Test
    fun signatureWritten() {
        composeRule.mainClock.autoAdvance = false
        show {
            Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                AromaSignature(emblemSize = 300.dp, onClick = {}, onClickLabel = "GitHub")
            }
        }
        shootFrames(100, 300, 500, 700, 1200) { composeRule.onRoot().captureRoboImage(look.file("signature_$it")) }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("de", dark = false), Look("de", dark = true))
    }
}
