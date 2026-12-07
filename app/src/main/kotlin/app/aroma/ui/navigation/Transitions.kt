package app.aroma.ui.navigation

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import app.aroma.ui.theme.Motion

/**
 * Fade-through with a slight drift; tab switches only fade, since tabs are siblings rather than depth.
 * With system animations off, the back gesture only cross-fades the pages.
 */
internal object Transitions {
    /** The old screen's fade-out and the new one's start delay, in ms. */
    private const val LEAVE = 90
    private const val ARRIVE_DELAY = 60

    /** Just enough to tell forward from back. */
    private fun drift(fullWidth: Int) = fullWidth / 24

    val leave: ExitTransition = fadeOut(leaving())

    val arrive: EnterTransition = fadeIn(arriving())

    private fun <T> leaving(): FiniteAnimationSpec<T> = tween(LEAVE, easing = LinearEasing)

    private fun <T> arriving(): FiniteAnimationSpec<T> =
        tween(Motion.PAGE - ARRIVE_DELAY, delayMillis = ARRIVE_DELAY, easing = LinearEasing)

    /** Linear, so the page stays under the finger during the back gesture. */
    private fun <T> underFinger(): FiniteAnimationSpec<T> = tween(Motion.PAGE, easing = LinearEasing)

    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (isTabSwitch()) arrive else slideInHorizontally(Motion.page()) { drift(it) } + arrive
    }

    val exit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (isTabSwitch()) leave else slideOutHorizontally(Motion.page()) { -drift(it) } + leave
    }

    val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (isTabSwitch()) arrive else slideInHorizontally(Motion.page()) { -drift(it) } + arrive
    }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (isTabSwitch()) leave else slideOutHorizontally(Motion.page()) { drift(it) } + leave
    }

    /**
     * The pop drift, driven by the finger and following its direction from either edge.
     * Replaces the library default, which would shrink the page.
     */
    val predictivePopEnter: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { edge ->
        slideInHorizontally(underFinger()) { -drift(it) * withFinger(edge) } + fadeIn(underFinger())
    }

    val predictivePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { edge ->
        slideOutHorizontally(underFinger()) { drift(it) * withFinger(edge) } + fadeOut(underFinger())
    }

    /** Back gesture with reduced motion: cross-fade only. */
    val predictiveFadeIn: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition = { fadeIn(underFinger()) }

    val predictiveFadeOut: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { fadeOut(underFinger()) }

    /** -1 for a swipe from the right edge, else 1. */
    private fun withFinger(edge: Int): Int = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1

    /** [page]'s own fade, also under the back gesture, for the bar and the rail to keep in step with it. */
    fun pageFade(page: Transition.Segment<EnterExitState>): FiniteAnimationSpec<Float> =
        if (page.targetState == EnterExitState.Visible) arriving() else leaving()

    private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
        initialState.destination.tab() != null && targetState.destination.tab() != null
}
