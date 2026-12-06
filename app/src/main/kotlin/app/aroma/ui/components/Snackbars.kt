package app.aroma.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.delay

/** Snackbars that swipe away to either side and fade in and out without resizing. */
@Composable
fun AromaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val current = state.currentSnackbarData
    val accessibility = LocalAccessibilityManager.current
    // Dismisses after the requested duration, extended to the user's accessibility timeout.
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        delay(current.visuals.duration.millis(current.visuals.actionLabel != null, accessibility))
        current.dismiss()
    }
    val drift = with(LocalDensity.current) { if (reducedMotion()) 0 else Motion.Drift.roundToPx() }
    AnimatedContent(
        targetState = current,
        transitionSpec = {
            val arrive = fadeIn(Motion.edge()) + slideInVertically(Motion.state()) { drift }
            val leave = fadeOut(Motion.edge()) + slideOutVertically(Motion.edge()) { drift / 2 }
            // Size snaps so each message stays anchored to the bottom while animating.
            arrive togetherWith leave using SizeTransform(clip = false) { _, _ -> snap() }
        },
        contentAlignment = Alignment.BottomCenter,
        // Leaves room for the shadow so it is not clipped while fading.
        modifier =
            modifier
                .offset(y = ShadowFall)
                .padding(horizontal = PageMargin - ShadowRoom),
        label = "snackbar",
    ) { data ->
        if (data == null) return@AnimatedContent
        Box(Modifier.padding(start = ShadowRoom, end = ShadowRoom, top = ShadowRoom, bottom = ShadowFall)) { Message(data) }
    }
}

/** Shadow extent beyond the message's sides and top, and below it. */
private val ShadowRoom = Space.s24
private val ShadowFall = Space.s48

@Composable
private fun Message(data: SnackbarData) {
    val colors = AromaTheme.colors
    val shape = AromaTheme.shapes.box
    SwipeToDismissBox(
        state = rememberSwipeToDismissBoxState(),
        backgroundContent = {},
        onDismiss = { data.dismiss() },
        modifier =
            Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
                dismiss {
                    data.dismiss()
                    true
                }
            },
    ) {
        Snackbar(
            snackbarData = data,
            shape = shape,
            containerColor = colors.ink,
            contentColor = colors.onInk,
            actionColor = colors.accentSoft,
            modifier = Modifier.layeredShadow(AromaTheme.shadows.menu, shape),
        )
    }
}

/** Material's durations, extended to the user's accessibility timeout where that is longer. */
private fun SnackbarDuration.millis(hasAction: Boolean, accessibility: AccessibilityManager?): Long {
    val original =
        when (this) {
            SnackbarDuration.Short -> SHORT
            SnackbarDuration.Long -> LONG
            SnackbarDuration.Indefinite -> Long.MAX_VALUE
        }
    return accessibility?.calculateRecommendedTimeoutMillis(
        original,
        containsIcons = true,
        containsText = true,
        containsControls = hasAction,
    ) ?: original
}

private const val SHORT = 4000L
private const val LONG = 10000L
