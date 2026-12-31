package app.aroma.ui.navigation

import androidx.activity.BackEventCompat
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigation.NavBackStackEntry
import app.aroma.ui.theme.Motion

/**
 * Of two pages only the upper one fades and moves, and the lower one stays as it is until it is covered or alone. If both of them
 * faded, the ground would show between them, and every photo would flicker. A page that opens lies above the one before it.
 */
internal object Transitions {
    /** Time for a page to read what it shows. */
    private const val DELAY = 60

    private fun drift(fullWidth: Int) = fullWidth / 24

    private fun <T> change(): FiniteAnimationSpec<T> = tween(Motion.PAGE - DELAY, DELAY, LinearEasing)

    private fun <T> underFinger(): FiniteAnimationSpec<T> = tween(Motion.PAGE, easing = LinearEasing)

    val enter: AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition = {
        if (isTabSwitch()) fadeIn(change()) else slideInHorizontally(Motion.page()) { drift(it) } + fadeIn(change())
    }

    val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition = {
        if (isTabSwitch()) fadeOut(change()) else slideOutHorizontally(Motion.page()) { drift(it) } + fadeOut(change())
    }

    val predictivePopExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { edge ->
        slideOutHorizontally(underFinger()) { drift(it) * withFinger(edge) } + fadeOut(underFinger())
    }

    val predictiveFadeOut: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition = { fadeOut(underFinger()) }

    private fun withFinger(edge: Int): Int = if (edge == BackEventCompat.EDGE_RIGHT) -1 else 1

    /** The tabs come and go with their page. */
    fun <T> withPage(): FiniteAnimationSpec<T> = change()

    private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabSwitch(): Boolean =
        initialState.destination.tab() != null && targetState.destination.tab() != null
}
