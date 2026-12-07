package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A page that runs on beneath a floating action bar still brings a field into view above the bar. */
@RunWith(RobolectricTestRunner::class)
class BarsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a field brought into view from below stops above the bar`() {
        val field = BringIntoViewRequester()
        lateinit var scope: CoroutineScope
        compose.setContent {
            scope = rememberCoroutineScope()
            Column(
                Modifier
                    .height(PAGE)
                    .testTag(PAGE_TAG)
                    .verticalScroll(rememberScrollState())
                    .inViewAboveBar(BAR),
            ) {
                Spacer(Modifier.height(PAGE * 2))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(FIELD)
                        .bringIntoViewRequester(field)
                        .testTag(FIELD_TAG),
                )
                Spacer(Modifier.height(PAGE))
            }
        }

        compose.runOnIdle { scope.launch { field.bringIntoView() } }
        compose.waitForIdle()

        val page = compose.onNodeWithTag(PAGE_TAG).getBoundsInRoot()
        val shown = compose.onNodeWithTag(FIELD_TAG).getBoundsInRoot()
        assertEquals((page.bottom - BAR).value, shown.bottom.value, HALF_DP)
    }

    private companion object {
        val PAGE = 400.dp
        val BAR = 96.dp
        val FIELD = 48.dp
        const val PAGE_TAG = "page"
        const val FIELD_TAG = "field"
        const val HALF_DP = 0.5f
    }
}
