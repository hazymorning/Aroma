package app.aroma.feature.cook

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.graphics.scale
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoRequest
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.abs

/** The photo of the dish behind everything, so far out of focus and so far covered that only its colours are left. */
@Composable
internal fun DishGround(photo: Photo?, modifier: Modifier = Modifier) {
    val ground = AromaTheme.colors.background
    Box(modifier.background(ground)) {
        if (photo == null) return@Box
        AsyncImage(
            model =
                ImageRequest
                    .Builder(LocalContext.current)
                    .data(PhotoRequest(photo, PhotoSize.Small))
                    .size(POINTS)
                    .transformations(OutOfFocus)
                    // Under the usual key it would stand in for the thumbnail everywhere else.
                    .memoryCacheKey("ground:${photo.id}")
                    .crossfade(Motion.IMAGE)
                    .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            colorFilter = Vivid,
            modifier = Modifier.matchParentSize(),
        )
        Spacer(Modifier.matchParentSize().background(ground.copy(alpha = if (AromaTheme.colors.isDark) COVERED else COVERED_BY_DAY)))
    }
}

/**
 * Puts the photo out of focus once, when it is loaded. A layer that blurs would need Android 12, and stays empty there when the
 * photo comes in slowly.
 */
private object OutOfFocus : Transformation() {
    override val cacheKey = "outOfFocus"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val width = input.width
        val height = input.height
        val points = IntArray(width * height).also { input.getPixels(it, 0, width, 0, 0, width, height) }
        val soft = (1..PASSES).fold(points) { sharper, _ -> softened(sharper, width, height) }
        // Twice as many points each time leave no edges between them.
        return (1..DOUBLINGS).fold(Bitmap.createBitmap(soft, width, height, Bitmap.Config.ARGB_8888)) { small, _ ->
            small.scale(small.width * 2, small.height * 2)
        }
    }

    /** Each point takes on something of the ones around it. */
    private fun softened(points: IntArray, width: Int, height: Int) =
        IntArray(points.size) { at ->
            var red = 0
            var green = 0
            var blue = 0
            for (down in -1..1) {
                for (right in -1..1) {
                    val x = (at % width + right).coerceIn(0, width - 1)
                    val y = (at / width + down).coerceIn(0, height - 1)
                    val color = points[y * width + x]
                    val share = (2 - abs(right)) * (2 - abs(down))
                    red += color.red * share
                    green += color.green * share
                    blue += color.blue * share
                }
            }
            Color.rgb(red / SHARES, green / SHARES, blue / SHARES)
        }

    private const val PASSES = 3
    private const val DOUBLINGS = 2
    private const val SHARES = 16
}

private const val POINTS = 32
private const val COVERED = 0.74f
private const val COVERED_BY_DAY = 0.84f
private val Vivid = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.25f) })
