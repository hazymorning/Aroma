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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow

val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

@Immutable
class ScrollToTop(val reselected: Flow<Unit> = emptyFlow(), val visit: Int = 0)

val LocalScrollToTop = staticCompositionLocalOf { ScrollToTop() }

@Composable
fun FollowTabBar(list: LazyListState) {
    ScrollToTopFromTab(list)
    RaiseTabBarOver(list)
}

@Composable
private fun ScrollToTopFromTab(state: LazyListState) {
    val top = LocalScrollToTop.current
    LaunchedEffect(state, top.reselected) { top.reselected.collectLatest { state.animateScrollToItem(0) } }
    val visit = top.visit
    var shown by rememberSaveable { mutableIntStateOf(visit) }
    if (shown != visit) {
        SideEffect {
            state.requestScrollToItem(0)
            shown = visit
        }
    }
}

val LocalTabBarLift = staticCompositionLocalOf<TabBarLift?> { null }

@Stable
class TabBarLift {
    internal var beneath by mutableStateOf<State<Boolean>?>(null)

    val raised: Boolean get() = beneath?.value == true
}

@Composable
private fun RaiseTabBarOver(state: LazyListState) {
    val lift = LocalTabBarLift.current ?: return
    val bar = with(LocalDensity.current) { LocalBottomBarInset.current.roundToPx() }
    val beneath = remember(state, bar) { derivedStateOf { state.reachesBeneath(bar) } }
    DisposableEffect(lift, beneath) {
        lift.beneath = beneath
        onDispose { if (lift.beneath === beneath) lift.beneath = null }
    }
}

private fun LazyListState.reachesBeneath(bar: Int): Boolean {
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return false
    return last.index < info.totalItemsCount - 1 || last.offset + last.size > info.viewportEndOffset - bar
}
