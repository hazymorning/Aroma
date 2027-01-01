package app.aroma.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.aroma.R
import app.aroma.feature.cook.CookingBar
import app.aroma.feature.cook.CookingBarActions
import app.aroma.feature.cook.CookingBarUi
import app.aroma.feature.cook.CookingBarViewModel
import app.aroma.ui.components.BarGap
import app.aroma.ui.components.barLift
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion

/**
 * The bar of the dish being cooked, on the pages of the tabs only. It slides in for a dish that is new to it. When the cook
 * comes back from another page, it stands there already.
 */
@Composable
internal fun BoxScope.CookingBarHost(vm: CookingBarViewModel, pages: PagesInView, nav: NavController, snackbar: SnackbarHostState) {
    val messages = rememberMessages(snackbar)
    val resources = LocalResources.current
    var known by rememberSaveable { mutableStateOf<String?>(null) }
    val inView = pages.all.values.toList()
    val ofTabs = inView.filter { it.tab != null }
    if (ofTabs.isEmpty()) return

    val bar = pages.cooking.value
    val dish = bar?.recipeId
    val shown = remember { MutableTransitionState(dish != null && dish == known) }
    shown.targetState = dish != null && !WindowInsets.isImeVisible
    LaunchedEffect(dish) { known = dish }
    // While it leaves it still shows what it was for.
    val last = remember { Ref<CookingBarUi>() }
    last.value = bar ?: last.value

    val atSide = LocalWindowLayout.current.tabsAtSide
    AnimatedVisibility(
        visibleState = shown,
        enter = slideInVertically(Motion.state()) { it / 2 } + fadeIn(Motion.state()),
        exit = slideOutVertically(Motion.state()) { it / 2 } + fadeOut(Motion.edge()),
        modifier =
            Modifier
                .align(if (atSide) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(start = BarMargin, end = BarMargin, bottom = barLift() + if (atSide) 0.dp else TabBarHeight + BarGap)
                .graphicsLayer { alpha = if (ofTabs.size == inView.size) 1f else ofTabs.first().shown.value },
    ) {
        CookingBar(
            bar = last.value ?: return@AnimatedVisibility,
            actions =
                CookingBarActions(
                    onOpen = { vm.goOn()?.let { nav.cook(it.recipeId, it.scale) } },
                    onEnd = {
                        vm.end()?.let { ended ->
                            val stopped = ended.timers.count { it.isRunning }
                            val text =
                                if (stopped == 0) {
                                    resources.getString(R.string.cook_ended)
                                } else {
                                    resources.getQuantityString(R.plurals.cook_ended_with_timers, stopped)
                                }
                            messages.offerUndo(text) { vm.undo(ended) }
                        }
                    },
                    onStopTimer = vm::stopTimer,
                ),
        )
    }
}
