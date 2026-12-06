package app.aroma.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalTonalFill
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow

private val BarPadding = Space.s16

/** [BottomActionBar] height without the navigation bar inset. */
val ActionBarHeight: Dp = BarPadding + 48.dp + BarPadding

/** Space a [BottomActionBar] covers at the bottom of the window, navigation bar included. */
@Composable
fun actionBarInset(): Dp = ActionBarHeight + with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }

/** Pinned bar for a page's main action: [IconButtonPlace.Bar] icons, then one primary button. */
@Composable
fun BottomActionBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = AromaTheme.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .layeredShadow(AromaTheme.shadows.bottomBar)
                .background(colors.bar)
                .navigationBarsPadding()
                .heightIn(min = ActionBarHeight)
                .padding(BarPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        CompositionLocalProvider(LocalTonalFill provides colors.surfaceOnBar) { content() }
    }
}
