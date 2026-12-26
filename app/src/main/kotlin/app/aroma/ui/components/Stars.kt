package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.TouchTarget
import kotlin.math.roundToInt

@Composable
internal fun RatingStars(rating: Double) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (star in Stars) Star(star, rating, 14.dp)
    }
}

@Composable
fun RatingInput(
    rating: Double?,
    starSize: Dp,
    onRate: (Int) -> Unit,
    modifier: Modifier = Modifier,
    clearable: Boolean = false,
) {
    val description = ratingDescription(rating)
    val chosen = rating?.roundToInt()
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(modifier) {
        val target = if (constraints.hasBoundedWidth) minOf(TouchTarget, maxWidth / 5).coerceAtLeast(starSize) else TouchTarget
        Row(Modifier.semantics { contentDescription = description }.selectableGroup()) {
            for (star in Stars) {
                val clears = clearable && star == chosen
                val fill = remember { Animatable(1f) }
                val lit = isLit(star, rating)
                LaunchedEffect(lit) {
                    if (lit) {
                        fill.snapTo(FILL_FROM)
                        fill.animateTo(1f, tween(Motion.EDGE, delayMillis = STAR_STAGGER_MILLIS * (star - 1)))
                    }
                }
                Box(
                    Modifier
                        .size(target)
                        .selectable(selected = star == chosen, role = Role.RadioButton) {
                            haptics.performHapticFeedback(if (clears) HapticFeedbackType.ToggleOff else HapticFeedbackType.Confirm)
                            onRate(if (clears) 0 else star)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Star(
                        star,
                        rating,
                        starSize,
                        Modifier.graphicsLayer { alpha = fill.value },
                        if (clears) stringResource(R.string.rating_remove) else pluralStringResource(R.plurals.rating_set, star, star),
                    )
                }
            }
        }
    }
}

@Composable
private fun Star(
    star: Int,
    rating: Double?,
    size: Dp,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Icon(
        painterResource(
            when {
                rating != null && rating >= star -> R.drawable.ic_star_filled
                isLit(star, rating) -> R.drawable.ic_star_half_filled
                else -> R.drawable.ic_star
            },
        ),
        contentDescription = description,
        tint = if (isLit(star, rating)) AromaTheme.colors.accent else AromaTheme.colors.inkTertiary,
        modifier = modifier.size(size),
    )
}

private val Stars = 1..5

private fun isLit(star: Int, rating: Double?): Boolean = rating != null && rating >= star - 0.5

@Composable
@ReadOnlyComposable
fun ratingDescription(rating: Double?): String =
    if (rating == null) stringResource(R.string.rating_none) else stringResource(R.string.rating_description, rating)

private const val FILL_FROM = 0.4f
private const val STAR_STAGGER_MILLIS = 50

fun ratingTouchInset(starSize: Dp): Dp = (TouchTarget - starSize) / 2
