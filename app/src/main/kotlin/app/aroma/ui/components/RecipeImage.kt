package app.aroma.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoRequest
import app.aroma.data.photo.largest
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.oklch
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

/** The photo of a dish, or while it has none a soft colour that goes with its [name]. */
@Composable
fun DishImage(
    photo: Photo?,
    name: String,
    size: PhotoSize,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    lettered: Boolean = true,
) {
    RecipeImage(photo, size, modifier, shape) { NoPhoto(name, Modifier.fillMaxSize(), lettered) }
}

/** The colour follows from the [name], so a dish looks the same everywhere. */
@Composable
internal fun NoPhoto(name: String, modifier: Modifier = Modifier, lettered: Boolean = true) {
    val isDark = AromaTheme.colors.isDark
    val (from, to) = remember(name, isDark) { groundOf(name, isDark) }
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(from, to))), contentAlignment = Alignment.Center) {
        val initial = initialOf(name) ?: return@BoxWithConstraints
        if (!lettered) return@BoxWithConstraints
        val letter = with(LocalDensity.current) { (minOf(maxWidth, maxHeight) * LETTER).toSp() }
        Text(
            text = initial,
            style = AromaTheme.type.monogram.copy(fontSize = letter, lineHeight = letter),
            color = AromaTheme.colors.ink.copy(alpha = if (isDark) 0.7f else 0.5f),
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/** One of the colours that food has, from tomatoes to blueberries, always the same for a [name]. */
internal fun hueOf(name: String): Float = FIRST_HUE + name.hashCode().mod(HUES) * NEXT_HUE

internal fun groundOf(name: String, isDark: Boolean): Pair<Color, Color> {
    val hue = hueOf(name)
    return if (isDark) {
        oklch(0.44f, 0.05f, hue) to oklch(0.32f, 0.04f, hue + HUE_SHIFT)
    } else {
        oklch(0.95f, 0.02f, hue) to oklch(0.89f, 0.036f, hue + HUE_SHIFT)
    }
}

private const val HUES = 9
private const val FIRST_HUE = 36f
private const val NEXT_HUE = 26f
private const val HUE_SHIFT = 20f
private const val LETTER = 0.4f

/**
 * With [outlined] a fine line holds a photo together that is as light as the page at its edge. Until it is read, whatever size
 * of it is in memory stands in for it. Only if that takes long, its place turns grey, since most photos are there sooner.
 */
@Composable
fun RecipeImage(
    image: Photo?,
    size: PhotoSize,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    outlined: Boolean = true,
    fallback: @Composable BoxScope.() -> Unit,
) {
    var failed by remember(image) { mutableStateOf(false) }
    var loaded by remember(image) { mutableStateOf(false) }
    val context = LocalContext.current
    val colors = AromaTheme.colors
    val fadeIn = (Motion.IMAGE * systemAnimationScale()).roundToInt()
    val line = (if (colors.isDark) Color.White else Color.Black).copy(alpha = OUTLINE)
    val shown = remember(image) { Animatable(if (image == null) 1f else 0f) }
    LaunchedEffect(failed) { if (failed) shown.animateTo(1f, tween(Motion.IMAGE, easing = Motion.Decelerate)) }
    val ground = remember(image) { Animatable(if (image == null) 1f else 0f) }
    LaunchedEffect(image, loaded) { if (!loaded) ground.comeLate() }
    Box(
        modifier =
            modifier
                .clip(shape)
                .drawWithCache {
                    val edge = shape.createOutline(this.size, layoutDirection, this)
                    val stroke = Stroke(HairLine.toPx() * 2)
                    onDrawWithContent {
                        drawRect(colors.surface, alpha = ground.value)
                        drawContent()
                        if (outlined && shape != RectangleShape) drawOutline(edge, line, if (loaded) 1f else ground.value, stroke)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        if (image == null || failed) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = shown.value }, contentAlignment = Alignment.Center, content = fallback)
        }
        if (image != null) {
            val inMemory = remember(image, size) { SingletonImageLoader.get(context).memoryCache?.largest(image) }
            AsyncImage(
                model =
                    ImageRequest
                        .Builder(context)
                        .data(PhotoRequest(image, size))
                        .placeholderMemoryCacheKey(inMemory)
                        .crossfade(fadeIn)
                        .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                onSuccess = {
                    failed = false
                    loaded = true
                },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private const val OUTLINE = 0.06f

fun Modifier.photoSize(ratio: Float, maxHeight: Dp): Modifier =
    layout { measurable, constraints ->
        val width = constraints.maxWidth
        val height = minOf((width / ratio).roundToInt(), maxHeight.roundToPx())
        val placeable = measurable.measure(Constraints.fixed(width, height))
        layout(width, height) { placeable.place(0, 0) }
    }
