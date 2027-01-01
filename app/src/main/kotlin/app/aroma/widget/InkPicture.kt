package app.aroma.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.layout.Box
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import kotlin.math.max
import kotlin.math.min

/**
 * A picture in two inks. Each ink is a mask that gets its colour only on the home screen, because a launcher can turn from light to dark
 * while Aroma isn't running.
 */
internal class InkPicture(val first: Bitmap?, val second: Bitmap?)

/** What the two inks are drawn in until they get their colours. */
internal object Ink {
    val First = Color.Red
    val Second = Color.Green
}

internal fun Context.inkPicture(size: IntSize, draw: DrawScope.() -> Unit): InkPicture {
    val sheet =
        picture(size) {
            drawRect(Color.Black)
            draw()
        }
    val pixels = IntArray(size.width * size.height)
    sheet.getPixels(pixels, 0, size.width, 0, 0, size.width, size.height)
    return InkPicture(
        first = mask(pixels, size) { it.red },
        // The first ink lies on the second and lets a part of it through at its edges, so the second is that much stronger there.
        second = mask(pixels, size) { if (it.red == FULL) 0 else min(it.green * FULL / (FULL - it.red), FULL) },
    )
}

/** Ends where the ink ends, on the right and at the bottom. Without any ink there is no mask. */
private inline fun Context.mask(pixels: IntArray, size: IntSize, strength: (Int) -> Int): Bitmap? {
    val ink = IntArray(pixels.size)
    var width = 0
    var height = 0
    pixels.forEachIndexed { at, pixel ->
        val strong = strength(pixel)
        if (strong > 0) {
            ink[at] = strong shl ALPHA
            width = max(width, at % size.width + 1)
            height = at / size.width + 1
        }
    }
    if (width == 0) return null
    val config = if (this is SampleContext) Bitmap.Config.ARGB_8888 else Bitmap.Config.ALPHA_8
    return Bitmap.createBitmap(resources.displayMetrics, width, height, config).apply {
        setPixels(ink, 0, size.width, 0, 0, width, height)
    }
}

internal fun Context.picture(size: IntSize, density: Density = Density(this), draw: DrawScope.() -> Unit): Bitmap {
    val bitmap = Bitmap.createBitmap(resources.displayMetrics, size.width, size.height, Bitmap.Config.ARGB_8888)
    val area = Size(size.width.toFloat(), size.height.toFloat())
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), area, draw)
    return bitmap
}

/** The [first] ink lies on the [second]. */
@Composable
internal fun InkImage(
    picture: InkPicture,
    first: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    second: ColorProvider = first,
    description: String? = null,
) {
    Box(if (description != null) modifier.semantics { contentDescription = description } else modifier) {
        picture.second?.let { Image(ImageProvider(it), contentDescription = null, colorFilter = ColorFilter.tint(second)) }
        picture.first?.let { Image(ImageProvider(it), contentDescription = null, colorFilter = ColorFilter.tint(first)) }
    }
}

/** In whole pixels, so that a picture is shown as it was drawn. */
internal fun Context.pixels(size: Dp): Int = with(Density(this)) { size.roundToPx() }

private const val FULL = 255
private const val ALPHA = 24
