package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.theme.AromaTheme

/**
 * Aroma's emblem over its name. Each time the emblem comes into view, its leaves grow out of the mark, and each time
 * the name does, its letters rise one after another. A tap does [onClick], if there is one.
 */
@Composable
fun AromaSignature(emblemSize: Dp, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, onClickLabel: String? = null) {
    val ink = AromaTheme.colors.inkTertiary
    val nameVector = ImageVector.vectorResource(R.drawable.aroma_wordmark)
    val letters = remember(nameVector) { pathsOf(nameVector) }
    val written = remember { Animatable(0f) }
    val growth = remember { Animatable(0f) }
    var inView by remember { mutableStateOf(false) }
    // A visit begins once a part is in view and ends once it is out of view, which resets it for the next visit.
    var emblemAway by remember { mutableStateOf(true) }
    var emblemVisits by remember { mutableIntStateOf(0) }
    var nameAway by remember { mutableStateOf(true) }
    var nameVisits by remember { mutableIntStateOf(0) }
    LaunchedEffect(emblemAway) { if (emblemAway) growth.snapTo(0f) }
    LaunchedEffect(emblemVisits) {
        if (emblemVisits > 0) growth.animateTo(GROWTH_SECONDS, tween((GROWTH_SECONDS * MILLIS).toInt(), easing = LinearEasing))
    }
    LaunchedEffect(nameAway) { if (nameAway) written.snapTo(0f) }
    LaunchedEffect(nameVisits) {
        if (nameVisits > 0) written.animateTo(1f, tween(NAME_MILLIS, NAME_DELAY_MILLIS, LinearEasing))
    }
    val name = stringResource(R.string.app_name)
    Column(
        modifier
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = onClickLabel,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ).semantics(mergeDescendants = true) { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AromaEmblem(
            turning = inView,
            growth = { growth.value },
            modifier =
                Modifier.size(emblemSize).onGloballyPositioned { coordinates ->
                    val seen = coordinates.boundsInWindow().height / coordinates.size.height
                    inView = seen >= SEEN_SHARE
                    if (seen <= 0f) {
                        emblemAway = true
                    } else if (emblemAway && inView) {
                        emblemAway = false
                        emblemVisits++
                    }
                },
        )
        Spacer(Modifier.height(NameGap))
        Canvas(
            Modifier.size(NameWidth, NameHeight + LetterRise).onGloballyPositioned { coordinates ->
                val seen = coordinates.boundsInWindow().height / coordinates.size.height
                if (seen <= 0f) {
                    nameAway = true
                } else if (nameAway && seen >= NAME_SEEN_SHARE) {
                    nameAway = false
                    nameVisits++
                }
            },
        ) { drawName(letters, written.value * NAME_MILLIS, ink) }
    }
}

/** The emblem's size at [share] of the window's width, at most [max], the largest it is drawn at there. */
@Composable
fun emblemSize(share: Float, max: Dp): Dp {
    val window = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) { (window * share).toDp() }.coerceAtMost(max)
}

/** Flattens [vector] into paths, applying group translations only. */
internal fun pathsOf(vector: ImageVector): List<Path> {
    val paths = mutableListOf<Path>()

    fun walk(group: VectorGroup, offset: Offset) {
        val moved = offset + Offset(group.translationX, group.translationY)
        group.forEach { node ->
            when (node) {
                is VectorPath -> {
                    paths +=
                        node.pathData
                            .toPath()
                            .apply { fillType = node.pathFillType }
                            .also { it.translate(moved) }
                }

                is VectorGroup -> {
                    walk(node, moved)
                }
            }
        }
    }
    walk(vector.root, Offset.Zero)
    return paths
}

/** Letters fade in and rise into place one after another, [millis] into the writing. */
private fun DrawScope.drawName(letters: List<Path>, millis: Float, ink: Color) {
    val unit = NameHeight.toPx() / NAME_VIEWPORT_HEIGHT
    val rise = LetterRise.toPx()
    letters.forEachIndexed { index, letter ->
        val shown = Ease.transform(((millis - index * LETTER_STEP) / LETTER_MILLIS).coerceIn(0f, 1f))
        if (shown > 0f) {
            translate(0f, rise * (1f - shown)) {
                scale(unit, unit, pivot = Offset.Zero) { drawPath(letter, ink, alpha = shown) }
            }
        }
    }
}

private val Ease = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)

private val NameGap = 20.dp
private val NameHeight = 20.dp
private val LetterRise = 6.dp

/** The wordmark's viewport, which sets its width at [NameHeight]. */
private const val NAME_VIEWPORT_WIDTH = 618.15f
private const val NAME_VIEWPORT_HEIGHT = 147.06f
private val NameWidth = NameHeight * (NAME_VIEWPORT_WIDTH / NAME_VIEWPORT_HEIGHT)

/** Visible share that counts as in view, for the emblem and for its name. */
private const val SEEN_SHARE = 0.6f
private const val NAME_SEEN_SHARE = 0.9f

private const val LETTER_STEP = 90f
private const val LETTER_MILLIS = 520f
private const val NAME_MILLIS = 1000

/** The name waits until the emblem's leaves are about half open, so the two do not compete. */
private const val NAME_DELAY_MILLIS = 700
private const val MILLIS = 1000f
