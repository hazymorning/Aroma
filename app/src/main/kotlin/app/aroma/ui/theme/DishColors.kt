package app.aroma.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.get
import androidx.core.graphics.scale
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.data.photo.PhotoRequest
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlin.math.atan2
import kotlin.math.hypot

/** The page of a dish, in the colour its food has on the [photo]. Without one it stays black and white. */
@Composable
internal fun DishTheme(photo: Photo?, content: @Composable () -> Unit) {
    val colors = AromaTheme.colors
    val hue = rememberFoodHue(photo)
    Tinted(remember(colors, hue) { colors.of(hue) }, content)
}

/** Only the accent comes from the [photo], where a page shows several dishes. */
@Composable
internal fun DishAccent(photo: Photo?, content: @Composable () -> Unit) {
    val colors = AromaTheme.colors
    val hue = rememberFoodHue(photo)
    Tinted(remember(colors, hue) { colors.copy(accent = colors.of(hue).accent) }, content)
}

/** For what stands on the photo of a dish: light letters and dark glass, in the light theme too. */
@Composable
internal fun OnPhoto(content: @Composable () -> Unit) {
    val colors = AromaTheme.colors
    val light =
        remember(colors) {
            (if (colors.isDark) colors else DarkColors.copy(accent = Color.White))
                .copy(ink = DarkColors.ink, inkSecondary = Color.White.copy(alpha = SOFT))
        }
    Tinted(light, content)
}

private const val SOFT = 0.9f

@Composable
private fun rememberFoodHue(photo: Photo?): Float? {
    val context = LocalContext.current.applicationContext
    val hue by produceState(photo?.let { known[it.id] }, photo) {
        value = photo?.let { known[it.id] ?: foodHue(context, it) }
    }
    return hue
}

private val known = LruCache<String, Float>(200)

private suspend fun foodHue(context: Context, photo: Photo): Float? {
    val request =
        ImageRequest
            .Builder(context)
            .data(PhotoRequest(photo, PhotoSize.Small))
            .size(SAMPLE, SAMPLE)
            .allowHardware(false)
            // So small it would take the place of the photo that the cards show.
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()
    val image = SingletonImageLoader.get(context).execute(request).image ?: return null
    return foodHueOf(image.toBitmap()).also { known.put(photo.id, it) }
}

/** The strongest hue around the middle of the photo, where the food is, in degrees. */
internal fun foodHueOf(photo: Bitmap): Float {
    val small = photo.scale(SAMPLE, SAMPLE)
    val hues = Array(HUES) { Mean() }
    for (y in 0 until SAMPLE) {
        for (x in 0 until SAMPLE) {
            val (light, a, b) = Color(small[x, y]).convert(ColorSpaces.Oklab)
            val chroma = hypot(a, b)
            if (light !in FoodLight || chroma < LEAST_CHROMA) continue
            val middle = SAMPLE / 2f
            val fromMiddle = hypot(x - middle, y - middle) / (middle * SQRT_2)
            hues[
                (
                    hueOf(
                        a,
                        b,
                    ) / 360 * HUES
                ).toInt().coerceAtMost(HUES - 1),
            ].add(a / chroma, b / chroma, chroma * (1.15f - fromMiddle * 0.7f))
        }
    }

    fun around(at: Int, part: (Mean) -> Float) = part(hues[at]) + (part(hues[(at + HUES - 1) % HUES]) + part(hues[(at + 1) % HUES])) / 2
    val strongest = (0 until HUES).maxBy { at -> around(at) { it.weight } }
    return hueOf(around(strongest) { it.a }, around(strongest) { it.b }).awayFromPink()
}

private class Mean {
    var a = 0f
    var b = 0f
    var weight = 0f

    fun add(a: Float, b: Float, weight: Float) {
        this.a += a * weight
        this.b += b * weight
        this.weight += weight
    }
}

private fun hueOf(a: Float, b: Float): Float = (Math.toDegrees(atan2(b, a).toDouble()).toFloat() + 360) % 360

/** Tomatoes and berries would turn pink when they are made lighter, so they lean towards apricot. */
private fun Float.awayFromPink(): Float = if (this < APRICOT || this > PINK) APRICOT else this

private const val SAMPLE = 48
private const val HUES = 24
private const val SQRT_2 = 1.41421f
private const val LEAST_CHROMA = 0.04f
private val FoodLight = 0.3f..0.95f
private const val APRICOT = 54f
private const val PINK = 330f
