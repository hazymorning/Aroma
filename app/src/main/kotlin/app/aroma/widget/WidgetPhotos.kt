package app.aroma.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.unit.Dp
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoRequest
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.size.Precision
import coil3.size.Scale
import coil3.toBitmap
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

/**
 * A recipe's [photo] at [size], from its small copy on the phone, through the app's image loader.
 * Software bitmaps without alpha, the lightest a launcher can be handed; null where it does not
 * load in time.
 */
internal suspend fun Context.recipePhoto(photo: Photo, size: Dp): Bitmap? =
    withTimeoutOrNull(PHOTO_PATIENCE) {
        val request =
            ImageRequest
                .Builder(this@recipePhoto)
                .data(PhotoRequest(photo, PhotoSize.Small))
                .size((size.value * resources.displayMetrics.density).roundToInt())
                .scale(Scale.FILL)
                .precision(Precision.INEXACT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .allowHardware(false)
                .build()
        (SingletonImageLoader.get(this@recipePhoto).execute(request) as? SuccessResult)?.image?.toBitmap()
    }

private val PHOTO_PATIENCE = 5.seconds
