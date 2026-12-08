package app.aroma.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Bottom space covered by the tab bar and navigation bar; tab screens pad their content by it. */
val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

/**
 * When the current page's list goes back to the top: each time its tab is [reselected], and for each [visit], that is
 * each time the tab is opened from elsewhere. Going back to the page is no visit.
 */
@Immutable
class ScrollToTop(val reselected: Flow<Unit> = emptyFlow(), val visit: Int = 0)

val LocalScrollToTop = staticCompositionLocalOf { ScrollToTop() }

/**
 * Scrolls the tab page's list back to the top when its tab is reselected, and starts it at the top when the tab is
 * opened from elsewhere. Back from a page opened over it, the list stays where it was.
 */
@Composable
fun ScrollToTopFromTab(state: LazyListState) {
    val top = LocalScrollToTop.current
    LaunchedEffect(state, top.reselected) { top.reselected.collect { state.animateScrollToItem(0) } }
    val visit = top.visit
    var shown by rememberSaveable { mutableIntStateOf(visit) }
    if (shown != visit) {
        // Before the list is first measured, so it never shows where it was.
        SideEffect {
            state.requestScrollToItem(0)
            shown = visit
        }
    }
}

/** Whether the tab page's content lies beneath the tab bar, which then casts its shadow; absent outside a tab page. */
val LocalTabBarLift = staticCompositionLocalOf<TabBarLift?> { null }

@Stable
class TabBarLift {
    internal var beneath by mutableStateOf<State<Boolean>?>(null)

    val raised: Boolean get() = beneath?.value == true
}

/**
 * The tab bar casts its shadow while content of [state] lies beneath it, as the head does above. Only the end's own
 * room passing under the bar, on a short page or where the page ends, leaves it clear.
 */
@Composable
fun RaiseTabBarOver(state: LazyListState) {
    val lift = LocalTabBarLift.current ?: return
    val bar = with(LocalDensity.current) { LocalBottomBarInset.current.roundToPx() }
    val beneath = remember(state, bar) { derivedStateOf { state.reachesBeneath(bar) } }
    DisposableEffect(lift, beneath) {
        lift.beneath = beneath
        onDispose { if (lift.beneath === beneath) lift.beneath = null }
    }
}

/** Whether an item lies under the last [bar] pixels of the viewport, or is still to come below. */
private fun LazyListState.reachesBeneath(bar: Int): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return false
    return last.index < info.totalItemsCount - 1 || last.offset + last.size > info.viewportEndOffset - bar
}
