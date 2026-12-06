package app.aroma.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Bottom space covered by the tab bar and navigation bar; tab screens pad their content by it. */
val LocalBottomBarInset = staticCompositionLocalOf { 0.dp }

/** Emits when the current page's tab is reselected. */
val LocalScrollToTop = staticCompositionLocalOf<Flow<Unit>> { emptyFlow() }

@Composable
fun ScrollToTopOnReselect(state: LazyListState) {
    val reselect = LocalScrollToTop.current
    LaunchedEffect(state, reselect) { reselect.collect { state.animateScrollToItem(0) } }
}

@Composable
fun ScrollToTopOnReselect(state: LazyGridState) {
    val reselect = LocalScrollToTop.current
    LaunchedEffect(state, reselect) { reselect.collect { state.animateScrollToItem(0) } }
}
