package app.aroma.widget

import android.content.Context
import android.os.Build
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.size
import androidx.glance.semantics.contentDescription
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.aroma.R
import app.aroma.ui.theme.Glyph

@Composable
internal fun WidgetSurface(modifier: GlanceModifier = GlanceModifier, content: @Composable () -> Unit) {
    val color = GlanceTheme.colors.background
    val ground =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.background(color).cornerRadius(android.R.dimen.system_app_widget_background_radius)
        } else {
            GlanceModifier.background(ImageProvider(R.drawable.widget_paper), colorFilter = ColorFilter.tint(color))
        }
    Box(modifier.fillMaxSize().appWidgetBackground().then(ground), content = content)
}

@Composable
internal fun WidgetGlyph(
    @DrawableRes icon: Int,
    color: ColorProvider,
    size: Dp = Glyph.nav,
) {
    Image(ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = GlanceModifier.size(size))
}

@Composable
internal fun Disc(color: ColorProvider, size: Dp, modifier: GlanceModifier = GlanceModifier, content: @Composable () -> Unit) {
    Box(
        modifier.size(size).background(ImageProvider(R.drawable.widget_circle), colorFilter = ColorFilter.tint(color)),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Words in the phone's own font. */
@Composable
internal fun PlainWords(
    text: String,
    size: TextUnit,
    color: ColorProvider,
    modifier: GlanceModifier = GlanceModifier,
    struck: Boolean = false,
) {
    val line = if (struck) TextDecoration.LineThrough else TextDecoration.None
    Text(text, modifier, TextStyle(color, size, textDecoration = line), maxLines = 3)
}

internal object WidgetSizes {
    val Narrow = 110.dp
    val Wide = 240.dp
    val Tall = 300.dp

    /** Lower than a row in portrait. */
    val Low = 90.dp
}

/** Of the widget itself. Before Android 12 it is that of [R.drawable.widget_paper]. */
internal val Context.widgetCorner: Dp
    get() = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 16.dp else dimension(android.R.dimen.system_app_widget_background_radius)

/** Of what lies [PictureInset] inside of the widget's edge, so both corners have the same middle. */
internal val Context.innerCorner: Dp get() = max(widgetCorner - PictureInset, 8.dp)

private fun Context.dimension(
    @DimenRes id: Int,
): Dp = (resources.getDimension(id) / resources.displayMetrics.density).dp

/** Between the edge of a widget and a picture on it. */
internal val PictureInset = 8.dp

/** Between the edge of a widget and its words. */
internal val WidgetPadding = 16.dp
internal val SmallInset = 8.dp

/** The room a line of words has above and below its letters. Without it, words and pictures keep the same distance to an edge. */
internal val LineAir = 3.dp
