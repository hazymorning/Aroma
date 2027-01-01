package app.aroma.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow

val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

@Immutable
class ScrollToTop(val reselected: Flow<Unit> = emptyFlow(), val visit: Int = 0)

val LocalScrollToTop = staticCompositionLocalOf { ScrollToTop() }

/** A tab that is tapped again, or opened from another one, starts at the top. */
@Composable
fun FollowTabBar(state: LazyListState) {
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
