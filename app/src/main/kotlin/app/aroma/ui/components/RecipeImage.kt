package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoFetcher
import app.aroma.data.photo.PhotoRequest
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlin.math.roundToInt

/**
 * Recipe photo with a hairline inner outline so light photos don't blend into the background.
 * [placeholder] is a smaller size already cached, e.g. by a card, shown until [size] loads.
 */
@Composable
fun RecipeImage(
    image: Photo?,
    size: PhotoSize,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    fallbackIconSize: Dp = 28.dp,
    @DrawableRes fallbackIcon: Int = R.drawable.ic_plate,
    placeholder: PhotoSize? = null,
) {
    var failed by remember(image) { mutableStateOf(false) }
    val colors = AromaTheme.colors
    val fadeIn = (Motion.IMAGE * systemAnimationScale()).roundToInt()
    val outline = if (colors.isDark) Color.White.copy(alpha = OUTLINE) else colors.ink.copy(alpha = OUTLINE)
    // Without a photo the plate shows at once; after a failed load it fades in.
    val plate = remember(image) { Animatable(if (image == null) 1f else 0f) }
    LaunchedEffect(failed) { if (failed) plate.animateTo(1f, tween(Motion.IMAGE, easing = Motion.Decelerate)) }
    Box(
        modifier =
            modifier
                .clip(shape)
                .background(colors.surfacePressed)
                .drawWithCache {
                    val edge = shape.createOutline(this.size, layoutDirection, this)
                    // 2 px stroke: the clip cuts the outer half, leaving a 1 px inner line.
                    val stroke = Stroke(width = 2f)
                    onDrawWithContent {
                        drawContent()
                        drawOutline(edge, outline, style = stroke)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        if (image == null || failed) {
            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = null,
                tint = colors.inkTertiary,
                modifier =
                    Modifier
                        .size(fallbackIconSize)
                        .graphicsLayer { alpha = plate.value },
            )
        }
        if (image != null) {
            AsyncImage(
                model =
                    ImageRequest
                        .Builder(LocalContext.current)
                        .data(PhotoRequest(image, size))
                        // Keyed by photo and size only, so the next screen can use a card's copy as placeholder.
                        .memoryCacheKey(PhotoFetcher.memoryKey(image, size))
                        .placeholderMemoryCacheKey(placeholder?.let { PhotoFetcher.memoryKey(image, it) })
                        .crossfade(fadeIn)
                        .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                onSuccess = { failed = false },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** Alpha of the photo's inner outline. */
private const val OUTLINE = 0.06f

/**
 * As wide as there is room for and [ratio] wide to high, but at most [maxHeight] tall: on a short window the
 * photo is cut down rather than pushing everything after it out of view.
 */
fun Modifier.photoSize(ratio: Float, maxHeight: Dp): Modifier =
    layout { measurable, constraints ->
        val width = constraints.maxWidth
        val height = minOf((width / ratio).roundToInt(), maxHeight.roundToPx())
        val placeable = measurable.measure(Constraints.fixed(width, height))
        layout(width, height) { placeable.place(0, 0) }
    }
