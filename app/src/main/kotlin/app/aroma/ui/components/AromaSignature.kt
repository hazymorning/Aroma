package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.LayoutCoordinates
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
import app.aroma.ui.theme.Space

@Composable
fun AromaSignature(emblemSize: Dp, onClick: () -> Unit, onClickLabel: String, modifier: Modifier = Modifier) {
    val ink = AromaTheme.colors.inkTertiary
    val nameVector = ImageVector.vectorResource(R.drawable.aroma_wordmark)
    val letters = remember(nameVector) { pathsOf(nameVector) }
    val growth = rememberVisits(SEEN_SHARE, GROWTH_SECONDS, tween((GROWTH_SECONDS * MILLIS_PER_SECOND).toInt(), easing = LinearEasing))
    val written = rememberVisits(NAME_SEEN_SHARE, 1f, tween(NAME_MILLIS, NAME_DELAY_MILLIS, LinearEasing))
    val name = stringResource(R.string.app_name)
    Column(
        modifier
            .clickable(interactionSource = null, indication = null, onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = name },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AromaEmblem(
            turning = growth.inView,
            growth = { growth.progress.value },
            modifier = Modifier.size(emblemSize).onGloballyPositioned(growth::see),
        )
        Spacer(Modifier.height(Space.s20))
        val height = nameVector.defaultHeight
        Canvas(
            Modifier
                .size(height * (nameVector.viewportWidth / nameVector.viewportHeight), height + LetterRise)
                .onGloballyPositioned(written::see),
        ) { drawName(letters, height.toPx() / nameVector.viewportHeight, written.progress.value * NAME_MILLIS, ink) }
    }
}

@Composable
private fun rememberVisits(share: Float, end: Float, spec: AnimationSpec<Float>): Visits {
    val visits = remember { Visits(share) }
    LaunchedEffect(visits.visiting) { if (visits.visiting) visits.progress.animateTo(end, spec) else visits.progress.snapTo(0f) }
    return visits
}

private class Visits(private val share: Float) {
    val progress = Animatable(0f)
    var inView by mutableStateOf(false)
        private set
    var visiting by mutableStateOf(false)
        private set

    fun see(part: LayoutCoordinates) {
        val seen = part.boundsInWindow().height / part.size.height
        inView = seen >= share
        visiting = seen > 0f && (visiting || inView)
    }
}

@Composable
@ReadOnlyComposable
fun emblemSize(share: Float, max: Dp): Dp {
    val window = LocalWindowInfo.current.containerSize.width
    return with(LocalDensity.current) { (window * share).toDp() }.coerceAtMost(max)
}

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

private fun DrawScope.drawName(letters: List<Path>, unit: Float, millis: Float, ink: Color) {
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

private val LetterRise = 6.dp
private const val SEEN_SHARE = 0.6f
private const val NAME_SEEN_SHARE = 0.9f

private const val LETTER_STEP = 90f
private const val LETTER_MILLIS = 520f
private const val NAME_MILLIS = 1000
private const val NAME_DELAY_MILLIS = 700
