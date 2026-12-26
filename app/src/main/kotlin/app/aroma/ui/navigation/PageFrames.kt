package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalScrollToTop
import app.aroma.ui.components.LocalTabBarLift
import app.aroma.ui.components.ScrollToTop
import app.aroma.ui.components.TabBarLift
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

@Stable
internal class PagesInView {
    val all = mutableStateMapOf<String, PageInView>()
    val reselected = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
}

@Immutable
internal class PageInView(
    val tab: Tab?,
    val besideRail: Boolean,
    val shown: State<Float>,
    val lift: TabBarLift?,
)

@Composable
internal fun AnimatedVisibilityScope.TabPage(entry: NavBackStackEntry, tab: Tab, pages: PagesInView, content: @Composable () -> Unit) {
    val lift = remember { TabBarLift() }
    val reselected = remember(tab, pages) { pages.reselected.filter { it == tab }.map { } }
    val visit by remember(entry) { entry.savedStateHandle.getStateFlow(VISIT, 0) }.collectAsState()
    CompositionLocalProvider(
        LocalBottomBarInset provides barInset(),
        LocalScrollToTop provides remember(reselected, visit) { ScrollToTop(reselected, visit) },
        LocalTabBarLift provides lift,
    ) {
        Page(entry, pages, tab = tab, lift = lift, content = content)
    }
}

@Composable
internal fun AnimatedVisibilityScope.Page(
    entry: NavBackStackEntry,
    pages: PagesInView,
    besideRail: Boolean = true,
    tab: Tab? = null,
    lift: TabBarLift? = null,
    content: @Composable () -> Unit,
) {
    val shown =
        transition.animateFloat(transitionSpec = { Transitions.pageFade(this) }, label = "pageShown") { state ->
            if (state == EnterExitState.Visible) 1f else 0f
        }
    DisposableEffect(pages, entry.id, besideRail, tab, lift, shown) {
        pages.all[entry.id] = PageInView(tab, besideRail, shown, lift)
        onDispose { pages.all.remove(entry.id) }
    }
    // A page that is leaving takes no more taps, so tapping the arrow twice does not close the page below too.
    val leaving by rememberUpdatedState(transition.targetState != EnterExitState.Visible)
    Box(
        Modifier
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (leaving) event.changes.forEach { it.consume() }
                    }
                }
            }.padding(start = if (besideRail) railInset() else 0.dp),
    ) {
        content()
    }
}
