package app.aroma.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** Beside the tabs a page begins below the status bar, so nothing of it lies above the page. */
internal val LocalBelowStatusBar = staticCompositionLocalOf { false }

val WindowInsets.Companion.pageTop: WindowInsets
    @Composable get() = if (LocalBelowStatusBar.current) WindowInsets(top = 0) else safeDrawing.only(WindowInsetsSides.Top)

@Composable
internal fun pageTopInset(): Dp = with(LocalDensity.current) { WindowInsets.pageTop.getTop(this).toDp() }

/** What the bar at the top of a page covers. */
@Composable
internal fun topBarInset(): Dp = pageTopInset() + TopBarHeight

/** The strip for the gestures at the lower edge of the window. */
@Composable
internal fun navigationInset(): Dp = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }

/** As much of that strip as no keyboard lies over. */
@Composable
internal fun openNavigationInset(): Dp {
    val density = LocalDensity.current
    val open = WindowInsets.navigationBars.exclude(WindowInsets.ime)
    // Read here, a page would be composed anew for each step of the keyboard on its way up.
    val height by remember(open, density) { derivedStateOf { open.getBottom(density) } }
    return with(density) { height.toDp() }
}
