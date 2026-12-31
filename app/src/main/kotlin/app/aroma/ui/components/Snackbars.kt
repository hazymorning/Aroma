package app.aroma.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.delay

@Composable
fun AromaSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    val current = state.currentSnackbarData
    val accessibility = LocalAccessibilityManager.current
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
            arrive togetherWith leave using SizeTransform(clip = false) { _, _ -> snap() }
        },
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier.offset(y = ShadowFall).padding(horizontal = PageMargin - ShadowRoom),
        label = "snackbar",
    ) { data ->
        if (data == null) return@AnimatedContent
        Box(Modifier.padding(start = ShadowRoom, end = ShadowRoom, top = ShadowRoom, bottom = ShadowFall)) { Message(data) }
    }
}

@Composable
private fun Message(data: SnackbarData) {
    val shape = AromaTheme.shapes.menu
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
        // Where large letters leave the message no room, the action goes below it.
        FlowRow(
            Modifier
                .widthIn(max = ReadingWidth)
                .fillMaxWidth()
                .layeredShadow(AromaTheme.shadows.menu, shape)
                .glass(shape)
                .padding(start = Space.s20, end = Space.s12),
            horizontalArrangement = Arrangement.End,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val action = data.visuals.actionLabel
            Text(
                text = data.visuals.message,
                style = AromaTheme.type.label,
                modifier = Modifier.weight(1f).padding(top = MessagePadding, bottom = MessagePadding, end = Space.s12),
            )
            if (action != null) Action(action, onClick = { data.performAction() })
        }
    }
}

private val MessagePadding = 18.dp

@Composable
private fun Action(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(PillHeight)
            .surface(AromaTheme.shapes.round, AromaTheme.colors.raised)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.s16),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = AromaTheme.type.buttonSmall, maxLines = 1)
    }
}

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
