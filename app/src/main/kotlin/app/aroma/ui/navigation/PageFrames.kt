package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation.NavBackStackEntry
import app.aroma.feature.cook.CookingBarUi
import app.aroma.ui.components.LocalBelowStatusBar
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.LocalPageComes
import app.aroma.ui.components.LocalScrollToTop
import app.aroma.ui.components.ScrollToTop
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

@Stable
internal class PagesInView(val cooking: State<CookingBarUi?>) {
    val all = mutableStateMapOf<String, PageInView>()
    val reselected = MutableSharedFlow<Tab>(extraBufferCapacity = 1)
    val hasCookingBar: Boolean by derivedStateOf { cooking.value != null }
}

@Immutable
internal class PageInView(val tab: Tab?, val besideRail: Boolean, val shown: State<Float>)

@Composable
internal fun AnimatedVisibilityScope.TabPage(entry: NavBackStackEntry, tab: Tab, pages: PagesInView, content: @Composable () -> Unit) {
    val reselected = remember(tab, pages) { pages.reselected.filter { it == tab }.map { } }
    val visit by remember(entry) { entry.savedStateHandle.getStateFlow(VISIT, 0) }.collectAsState()
    CompositionLocalProvider(
        LocalBottomBarInset provides barInset(pages.hasCookingBar),
        LocalScrollToTop provides remember(reselected, visit) { ScrollToTop(reselected, visit) },
    ) {
        Page(entry, pages, tab = tab, content = content)
    }
}

@Composable
internal fun AnimatedVisibilityScope.Page(
    entry: NavBackStackEntry,
    pages: PagesInView,
    besideRail: Boolean = true,
    tab: Tab? = null,
    content: @Composable () -> Unit,
) {
    val shown =
        transition.animateFloat(transitionSpec = { Transitions.withPage() }, label = "pageShown") { state ->
            if (state == EnterExitState.Visible) 1f else 0f
        }
    DisposableEffect(pages, entry.id, besideRail, tab, shown) {
        pages.all[entry.id] = PageInView(tab, besideRail, shown)
        onDispose { pages.all.remove(entry.id) }
    }
    // A page that is leaving takes no more taps, so tapping the arrow twice does not close the page below too.
    val leaving by rememberUpdatedState(transition.targetState != EnterExitState.Visible)
    // The status bar lies on the page and on the rail, and its signs are only readable if both are the same there: paper.
    val beside = besideRail && LocalWindowLayout.current.tabsAtSide
    val place =
        if (beside) {
            Modifier.padding(start = RailWidth).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
        } else {
            Modifier
        }
    val comes = transition.currentState != EnterExitState.Visible && transition.targetState == EnterExitState.Visible
    Box(
        Modifier
            .fillMaxSize()
            // Also below the rail, as the page before this one stays there until this one has come in.
            .background(AromaTheme.colors.background)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (leaving) event.changes.forEach { it.consume() }
                    }
                }
            }.then(place),
    ) {
        CompositionLocalProvider(LocalBelowStatusBar provides beside, LocalPageComes provides comes, content = content)
    }
}
