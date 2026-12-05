package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.data.AromaError
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** One line and an optional action, which wraps below rather than squeezing the text. */
@Composable
fun EmptyState(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    edge: Dp = PageMargin,
) {
    FlowRow(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = EmptyHeight)
                .padding(horizontal = edge),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = AromaTheme.type.bodySmall)
        if (actionLabel != null && onAction != null) TextAction(actionLabel, onAction)
    }
}

private val EmptyHeight = 48.dp

/** One-line error; pass [onRetry] only where retrying may help. */
@Composable
fun ErrorState(error: AromaError, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    EmptyState(
        text = stringResource(error.titleRes()),
        actionLabel = onRetry?.let { stringResource(R.string.action_retry) },
        onAction = onRetry,
        modifier = modifier,
    )
}

/** Pulsing placeholder that fades in after a delay, so fast loads show no grey flash. */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RectangleShape) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = SKELETON_LOW,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(Motion.PULSE / 2, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    val appear = remember { Animatable(0f) }
    LaunchedEffect(appear) { appear.animateTo(1f, tween(Motion.EDGE, delayMillis = Motion.SKELETON_DELAY, easing = Motion.Decelerate)) }
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha * appear.value }
            .clip(shape)
            .background(AromaTheme.colors.surfacePressed),
    )
}

/** Fades the skeleton out under the arriving content, so the page never goes blank; needs its own key. */
fun Modifier.skeletonRow(scope: LazyItemScope): Modifier =
    with(scope) { animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = tween(Motion.EDGE, easing = LinearEasing)) }

/** Placeholder for a line of text; [modifier] sets its width. */
@Composable
fun SkeletonLine(modifier: Modifier = Modifier) {
    Skeleton(modifier.height(Space.s12), shape = AromaTheme.shapes.round)
}

private const val SKELETON_LOW = 0.6f

/** Inline error under its field or button, announced by TalkBack; [hint] suggests a fix. */
@Composable
fun ErrorNote(title: String, message: String?, modifier: Modifier = Modifier, hint: String? = null) {
    val colors = AromaTheme.colors
    val type = AromaTheme.type
    // Centres the icon on the title's first line at any font size.
    val firstLine = with(LocalDensity.current) { type.label.lineHeight.toDp() }
    Row(
        modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Space.s8),
    ) {
        Box(Modifier.height(firstLine), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_error), contentDescription = null, tint = colors.error, modifier = Modifier.size(Glyph.meta))
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Text(title, style = type.label, color = colors.error)
            if (message != null) Text(message, style = type.bodySmall)
            if (hint != null) Text(hint, style = type.bodySmall)
        }
    }
}

/** Uses Mealie's own reason for a failed import when it gave one. */
@Composable
fun ErrorNote(error: AromaError, modifier: Modifier = Modifier, hint: String? = null) {
    ErrorNote(
        title = stringResource(error.titleRes()),
        message = (error as? AromaError.ImportFailed)?.detail ?: stringResource(error.messageRes()),
        modifier = modifier,
        hint = hint,
    )
}
