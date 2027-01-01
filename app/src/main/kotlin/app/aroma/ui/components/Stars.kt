package app.aroma.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A finger can also slide over the stars and rates where it lets go. Until then [onSlide] hears of every star it reaches, or of
 * none if Android takes the finger away. Where the rating is [clearable], a second tap on its star takes it back.
 */
@Composable
fun RatingInput(
    rating: Double?,
    starSize: Dp,
    onRate: (Int) -> Unit,
    modifier: Modifier = Modifier,
    target: Dp = TouchTarget,
    clearable: Boolean = false,
    onSlide: ((Int?) -> Unit)? = null,
) {
    val description = ratingDescription(rating)
    val chosen = rating?.roundToInt()
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(modifier) {
        val room = if (constraints.hasBoundedWidth) minOf(target, maxWidth / 5).coerceAtLeast(starSize) else target
        val slides =
            if (onSlide == null) {
                Modifier
            } else {
                Modifier.slidesOverStars(room, onRate) { star ->
                    if (star != null) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSlide(star)
                }
            }
        Row(Modifier.semantics { contentDescription = description }.selectableGroup().then(slides)) {
            for (star in Stars) {
                val stamp = remember { Animatable(1f) }
                val lit = isLit(star, rating)
                LaunchedEffect(lit) {
                    stamp.snapTo(if (lit) STAMP_FROM else 1f)
                    if (lit) {
                        stamp.animateTo(1f, tween(Motion.EDGE, delayMillis = STAR_STAGGER_MILLIS * (star - 1), easing = Motion.Decelerate))
                    }
                }
                val clears = clearable && star == chosen
                val label = if (clears) stringResource(R.string.rating_clear) else pluralStringResource(R.plurals.rating_set, star, star)
                Box(
                    Modifier
                        .size(room, target)
                        .selectable(selected = star == chosen, role = Role.RadioButton) {
                            haptics.performHapticFeedback(if (clears) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
                            onRate(if (clears) 0 else star)
                        }.semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    Star(
                        star,
                        rating,
                        starSize,
                        Modifier.graphicsLayer {
                            alpha = stamp.value
                            scaleX = stamp.value
                            scaleY = stamp.value
                        },
                    )
                }
            }
        }
    }
}

/** Large stars to rate with, and below them in a word what that many stars say. */
@Composable
internal fun RatingChoice(rating: Double?, onRate: (Int) -> Unit, modifier: Modifier = Modifier, clearable: Boolean = false) {
    var shown by remember(rating) { mutableStateOf(rating) }
    val words = stringArrayResource(R.array.rating_words)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        RatingInput(
            rating = shown,
            starSize = ChoiceStar,
            target = ChoiceStarTarget,
            clearable = clearable,
            onSlide = { shown = it?.toDouble() ?: rating },
            onRate = { stars ->
                shown = stars.toDouble().takeIf { it > 0 }
                onRate(stars)
            },
        )
        Crossfade(shown?.roundToInt(), animationSpec = Motion.edge(), label = "ratingWord") { stars ->
            Text(
                text = stars?.let { words[it.coerceIn(1, words.size) - 1] } ?: stringResource(R.string.cook_rate_question),
                style = AromaTheme.type.strong,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = Space.s12),
            )
        }
    }
}

private val ChoiceStar = 40.dp
private val ChoiceStarTarget = 60.dp

@Composable
private fun Modifier.slidesOverStars(star: Dp, onRate: (Int) -> Unit, onReach: (Int?) -> Unit): Modifier {
    val rate by rememberUpdatedState(onRate)
    val reach by rememberUpdatedState(onReach)
    val direction = LocalLayoutDirection.current
    return pointerInput(star, direction) {
        var at = 0

        fun follow(x: Float) {
            val along = if (direction == LayoutDirection.Rtl) size.width - x else x
            val now = (along / star.toPx()).toInt().coerceIn(0, Stars.last - 1) + 1
            if (now != at) reach(now)
            at = now
        }
        detectHorizontalDragGestures(
            onDragStart = {
                at = 0
                follow(it.x)
            },
            onDragEnd = { if (at > 0) rate(at) },
            onDragCancel = { reach(null) },
        ) { change, _ -> follow(change.position.x) }
    }
}

/** The sign for a rating that stands beside it in figures. */
@Composable
internal fun RatingStar(size: Dp, modifier: Modifier = Modifier) = Star(1, 1.0, size, modifier)

@Composable
private fun Star(star: Int, rating: Double?, size: Dp, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val share =
        when {
            rating == null -> 0f
            rating >= star -> 1f
            rating >= star - 0.5 -> 0.5f
            else -> 0f
        }
    Spacer(
        modifier.size(size).drawWithCache {
            val shape = starIn(this.size)
            onDrawBehind {
                if (share < 1f) drawPath(shape, colors.raised)
                val lit = this.size.width * share
                val left = if (layoutDirection == LayoutDirection.Rtl) this.size.width - lit else 0f
                if (share > 0f) clipRect(left, right = left + lit) { drawPath(shape, colors.accent) }
            }
        },
    )
}

/** Five points with round ends. */
private fun starIn(size: Size): Path {
    val outer = size.minDimension / 2
    val middle = Offset(size.width / 2, size.height / 2 + outer * STANDS_LOWER)
    val corners =
        List(POINTS * 2) { index ->
            val angle = PI.toFloat() * (index.toFloat() / POINTS - 0.5f)
            val reach = if (index % 2 == 0) outer else outer * INNER
            middle + Offset(cos(angle), sin(angle)) * reach
        }
    return Path().apply {
        corners.forEachIndexed { index, corner ->
            val round = if (index % 2 == 0) ROUND_POINT else ROUND_NOTCH
            val before = lerp(corner, corners[(index + corners.lastIndex) % corners.size], round)
            val after = lerp(corner, corners[(index + 1) % corners.size], round)
            if (index == 0) moveTo(before.x, before.y) else lineTo(before.x, before.y)
            quadraticTo(corner.x, corner.y, after.x, after.y)
        }
        close()
    }
}

private const val POINTS = 5
private const val INNER = 0.5f
private const val ROUND_POINT = 0.2f
private const val ROUND_NOTCH = 0.12f

/** Two of its five points are at the bottom, so its middle lies above that of its box. */
private const val STANDS_LOWER = 0.06f

private val Stars = 1..5

private fun isLit(star: Int, rating: Double?): Boolean = rating != null && rating >= star - 0.5

@Composable
@ReadOnlyComposable
fun ratingDescription(rating: Double?): String =
    if (rating == null) stringResource(R.string.rating_none) else stringResource(R.string.rating_description, rating)

private const val STAMP_FROM = 0.4f
private const val STAR_STAGGER_MILLIS = 50

fun ratingTouchInset(starSize: Dp): Dp = (TouchTarget - starSize) / 2
