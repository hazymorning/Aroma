package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.AromaError
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.layeredShadow
import kotlinx.coroutines.delay

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(horizontal = PageMargin),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        Text(text, style = AromaTheme.type.bodySmall, modifier = Modifier.alignByBaseline().padding(top = SectionTitleGap))
        if (actionLabel != null && onAction != null) TextAction(actionLabel, onAction, Modifier.alignByBaseline().endsWithWords())
    }
}

/** What can be tapped around the words of a button reaches into the gap below it. */
private fun Modifier.endsWithWords(): Modifier =
    layout { measurable, constraints ->
        val button = measurable.measure(constraints)
        layout(button.width, button.height - SectionTitleGap.roundToPx()) { button.place(0, 0) }
    }

/** A page that has nothing on it yet: a [picture] of what will be here, what it is for, and the way to begin. */
@Composable
fun EmptyPage(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    picture: (@Composable () -> Unit)? = null,
    actionLabel: String? = null,
    @DrawableRes actionIcon: Int? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(start = Space.s32, end = Space.s32, top = Space.s32),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (picture != null && !LocalWindowLayout.current.shortHeight) {
            picture()
            Spacer(Modifier.height(Space.s32))
        }
        Text(
            text = title,
            style = AromaTheme.type.feature,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (text != null) {
            Text(
                text = text,
                style = AromaTheme.type.body,
                color = AromaTheme.colors.inkSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = EmptyTextWidth).padding(top = Space.s8),
            )
        }
        if (actionLabel != null && onAction != null) {
            PrimaryButton(actionLabel, onAction, Modifier.padding(top = Space.s24), icon = actionIcon)
        }
        content()
    }
}

/** Where a search or a filter leaves nothing over, and the way back. */
@Composable
internal fun NothingFound(text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: () -> Unit = {}) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Space.s32, vertical = Space.s40),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = text,
            style = AromaTheme.type.strong,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = EmptyTextWidth).announcesChanges(),
        )
        if (actionLabel != null) SecondaryButton(actionLabel, onAction, Modifier.padding(top = Space.s20))
    }
}

private val EmptyTextWidth = 320.dp

/**
 * Three cards held like a hand of cards: the [photos] of dishes, or a soft colour for a dish without one. With [signs] the
 * cards are still empty and say how they get filled. The first of them lies in front.
 */
@Composable
internal fun DishFan(
    modifier: Modifier = Modifier,
    photos: List<Photo> = emptyList(),
    @DrawableRes signs: List<Int> = emptyList(),
    height: Dp = FanHeight,
) {
    val shape = RoundedCornerShape(height * FAN_CORNER)
    val card = Modifier.size(height * FAN_RATIO, height)
    Box(modifier.padding(horizontal = height * FAN_SPREAD).clearAndSetSemantics {}, contentAlignment = Alignment.TopCenter) {
        listOf(1 to -1f, 2 to 1f, 0 to 0f).forEach { (index, side) ->
            Box(
                card
                    .graphicsLayer {
                        rotationZ = side * FAN_TURN
                        translationX = side * height.toPx() * FAN_SPREAD
                        translationY = if (side == 0f) 0f else height.toPx() * FAN_LOWER
                    }.layeredShadow(AromaTheme.shadows.photo, shape),
            ) {
                // Its own ground, so that the card below does not show through.
                Box(Modifier.matchParentSize().clip(shape).background(AromaTheme.ground))
                if (signs.isEmpty()) {
                    DishImage(
                        photos.getOrNull(index),
                        FanNames[index],
                        PhotoSize.Small,
                        Modifier.matchParentSize(),
                        shape,
                        lettered = false,
                    )
                } else {
                    EmptyCard(signs.getOrNull(index), shape, side, Modifier.matchParentSize())
                }
            }
        }
    }
}

/** The sign stands in the part of the card that the one in front leaves free. */
@Composable
private fun EmptyCard(
    @DrawableRes sign: Int?,
    shape: Shape,
    side: Float,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val inFront = side == 0f
    val ground = if (inFront) Modifier.background(colors.sheet, shape) else Modifier
    val tone =
        if (!inFront) {
            colors.surface
        } else if (colors.isDark) {
            colors.raised
        } else {
            Color.Transparent
        }
    Box(modifier.then(ground).surface(shape, tone), contentAlignment = BiasAbsoluteAlignment(side * FREE_PART, 0f)) {
        if (sign != null) DecorativeIcon(sign, if (inFront) colors.ink else colors.inkSecondary, size = FanSign)
    }
}

/** A recipe comes from a photo, from a link or a text, or is written. */
internal val WaysToAdd = listOf(R.drawable.ic_photo_camera, R.drawable.ic_content_paste, R.drawable.ic_edit)

/** Their colours lie next to each other. */
private val FanNames = listOf("a", "b", "c")
private val FanHeight = 148.dp
private val FanSign = 30.dp
private const val FAN_RATIO = 0.8f
private const val FAN_CORNER = 0.2f
private const val FAN_TURN = 9f
private const val FAN_SPREAD = 0.42f
private const val FAN_LOWER = 0.06f
private const val FREE_PART = 0.62f

/** A list with nothing on it yet: a few rows whose words are still to come, each fainter than the one above. */
@Composable
internal fun ListPicture(modifier: Modifier = Modifier, done: Boolean = false) {
    Card(modifier.width(PictureWidth).clearAndSetSemantics {}, contentPadding = PaddingValues(Space.s20)) {
        PictureLines.forEachIndexed { index, share ->
            Row(
                Modifier
                    .padding(top = if (index == 0) 0.dp else Space.s16)
                    .graphicsLayer { alpha = if (done) 1f else 1f - index * PICTURE_FADE },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CheckCircle(done, size = 22.dp)
                Spacer(Modifier.width(Space.s12))
                Box(Modifier.fillMaxWidth(share).height(10.dp).background(AromaTheme.colors.raised, CircleShape))
            }
        }
    }
}

private val PictureWidth = 216.dp
private val PictureLines = listOf(0.82f, 0.56f, 0.7f)
private const val PICTURE_FADE = 0.3f

@Composable
fun ErrorState(error: AromaError, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    EmptyState(
        text = stringResource(error.titleRes()),
        actionLabel = onRetry?.let { stringResource(R.string.action_retry) },
        onAction = onRetry,
        modifier = modifier,
    )
}

@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = RectangleShape) {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = SKELETON_LOW,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(Motion.PULSE / 2, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonAlpha",
    )
    Box(
        modifier
            .showsLate()
            .graphicsLayer { this.alpha = alpha }
            .clip(shape)
            .background(AromaTheme.colors.surface),
    )
}

@Composable
internal fun Modifier.showsLate(): Modifier {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(shown) { shown.comeLate() }
    return graphicsLayer { alpha = shown.value }
}

/** The wait is none of the animation, which has no length where the system's animations are off. */
internal suspend fun Animatable<Float, AnimationVector1D>.comeLate() {
    delay(Motion.LATE)
    animateTo(1f, Motion.edge())
}

fun Modifier.skeletonRow(scope: LazyItemScope): Modifier =
    with(scope) { animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = tween(Motion.EDGE, easing = LinearEasing)) }

@Composable
fun SkeletonLine(modifier: Modifier = Modifier) {
    Skeleton(modifier.height(Space.s12), shape = AromaTheme.shapes.round)
}

@Composable
fun LinesSkeleton(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s16)) {
        listOf(1f, 1f, 0.8f).forEach { SkeletonLine(Modifier.fillMaxWidth(it)) }
    }
}

private const val SKELETON_LOW = 0.6f

@Composable
fun ErrorNote(title: String, message: String, modifier: Modifier = Modifier, hint: String? = null) {
    val colors = AromaTheme.colors
    val type = AromaTheme.type
    Row(modifier.fillMaxWidth().announcesChanges(), horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
        Box(Modifier.onFirstLine(type.label)) {
            DecorativeIcon(R.drawable.ic_error, colors.error, Modifier.onStartMargin(R.drawable.ic_error, Glyph.meta), Glyph.meta)
        }
        Column(verticalArrangement = Arrangement.spacedBy(Space.s4)) {
            Text(title, style = type.label, color = colors.error)
            Text(message, style = type.bodySmall)
            if (hint != null) Text(hint, style = type.bodySmall)
        }
    }
}

/** Mealie's own words say best why an import there failed. */
@Composable
fun ErrorNote(error: AromaError, modifier: Modifier = Modifier, hint: String? = null) {
    ErrorNote(
        title = stringResource(error.titleRes()),
        message = (error as? AromaError.ImportFailed)?.detail ?: stringResource(error.messageRes()),
        modifier = modifier,
        hint = hint,
    )
}

fun Modifier.announcesChanges(): Modifier = semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
