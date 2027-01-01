package app.aroma.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import android.util.SizeF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.os.BundleCompat
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.layout.ContentScale
import androidx.glance.layout.size
import app.aroma.ui.components.groundOf
import app.aroma.ui.components.wordShade
import app.aroma.ui.theme.DarkColors
import app.aroma.ui.theme.foodHueOf
import app.aroma.ui.theme.of
import kotlin.math.max

/** What stands for a dish: its [photo], or a colour that goes with its [name]. */
internal data class Dish(val name: String, val photo: Bitmap?) {
    /** As on the page of the dish, the colour of the food in its photo. */
    val accent: Color by lazy { photo?.let { DarkColors.of(foodHueOf(it)).accent } ?: OnPicture.quiet }
}

/** The colours of words on a picture. */
internal object OnPicture {
    val ink = Color.White
    val quiet = Color(0xFFDADADC)
}

/**
 * The [dish] in a picture of just this [size], as not every launcher rounds corners. It gets darker towards its foot where [words]
 * of this height stand. A small picture without a photo has a letter instead.
 */
@Composable
internal fun DishImage(
    dish: Dish,
    size: DpSize,
    corner: Dp,
    modifier: GlanceModifier = GlanceModifier,
    words: Dp? = null,
    drawing: (key: Any, draw: () -> Bitmap) -> Bitmap = { _, draw -> draw() },
) {
    val context = LocalContext.current
    val typesetter = rememberTypesetter()
    val density = if (words != null) coverDensity() else Density(context)
    val picture =
        remember(context, dish, size, corner, words, density) {
            drawing(listOf(dish, size, corner, words)) { context.dishPicture(typesetter, dish, size, corner, words, density) }
        }
    Image(ImageProvider(picture), contentDescription = null, modifier.size(size.width, size.height), ContentScale.FillBounds)
}

/**
 * The system limits the memory for all pictures of a widget. A phone takes it in two sizes, but a foldable in those of both its
 * displays, so there the large photos are coarser.
 */
@Composable
private fun coverDensity(): Density {
    val full = Density(LocalContext.current)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return full
    val options = LocalAppWidgetOptions.current
    val sizes = BundleCompat.getParcelableArrayList(options, AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
    val widths = sizes.distinctBy { it.width }.size
    return if (widths > WIDTHS_ON_PHONES) Density(minOf(full.density, COARSE), full.fontScale) else full
}

private const val WIDTHS_ON_PHONES = 2
private const val COARSE = 2f

private fun Context.dishPicture(
    typesetter: Typesetter,
    dish: Dish,
    size: DpSize,
    corner: Dp,
    words: Dp?,
    density: Density,
): Bitmap =
    picture(with(density) { IntSize(size.width.roundToPx(), size.height.roundToPx()) }, density) {
        val round = CornerRadius(corner.toPx())
        val ground =
            dish.photo?.let { ShaderBrush(it.filling(this.size)) } ?: Brush.linearGradient(groundOf(dish.name, isDark = true).toList())
        drawRoundRect(ground, cornerRadius = round)
        if (dish.photo == null && words == null) {
            typesetter.letter(dish.name, this.size.minDimension * LETTER)?.let { letter ->
                drawText(letter, topLeft = center - Offset(letter.size.width / 2f, letter.size.height / 2f))
            }
        }
        if (words != null) {
            val shade = if (dish.photo != null) wordShade(this.size.height, words.toPx(), ShadeAbove.toPx()) else LightShade
            drawRoundRect(Brush.verticalGradient(*shade), cornerRadius = round)
        }
    }

/** The photo, cropped to an [area]. */
private fun Bitmap.filling(area: Size): Shader {
    val scale = max(area.width / width, area.height / height)
    val matrix =
        Matrix().apply {
            setScale(scale, scale)
            postTranslate((area.width - width * scale) / 2, (area.height - height * scale) / 2)
        }
    return BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(matrix)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
}

private val ShadeAbove = 64.dp

private val LightShade = arrayOf(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.3f))

private const val LETTER = 0.4f
