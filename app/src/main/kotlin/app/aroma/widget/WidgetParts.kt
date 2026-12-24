package app.aroma.widget

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import app.aroma.R

@Composable
internal fun WidgetSurface(
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = GlanceTheme.colors.background,
    content: @Composable () -> Unit,
) {
    val paper =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            GlanceModifier.background(color).cornerRadius(android.R.dimen.system_app_widget_background_radius)
        } else {
            GlanceModifier.fill(color, R.drawable.widget_paper)
        }
    Box(modifier.fillMaxSize().appWidgetBackground().then(paper), content = content)
}

internal fun GlanceModifier.fill(
    color: ColorProvider,
    @DrawableRes shape: Int,
): GlanceModifier = background(ImageProvider(shape), colorFilter = ColorFilter.tint(color))

@Composable
internal fun WidgetGlyph(
    @DrawableRes icon: Int,
    color: ColorProvider = GlanceTheme.colors.onSurfaceVariant,
    size: Dp = GlyphSize,
) {
    Image(ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = GlanceModifier.size(size))
}

@Composable
internal fun CentredGlyph(
    @DrawableRes icon: Int,
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = GlanceTheme.colors.onSurfaceVariant,
    size: Dp = GlyphSize,
) {
    Box(modifier, contentAlignment = Alignment.Center) { WidgetGlyph(icon, color, size) }
}

@Composable
internal fun WidgetHeader(
    title: String,
    subtitles: List<String>,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    action: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val width = size.width - WidgetPadding - if (action != null) TargetSize else WidgetPadding
    val serif = if (width >= LargeTitleWidth) Serif.Section else Serif.CardTitle
    val room = size.height - HeaderInset * 2
    val lines = context.serifLines(title, serif, width, maxLines = if (room >= context.linesHeight(serif, 2)) 2 else 1)
    val subtitled = lines == 1 && subtitles.isNotEmpty() && room >= context.linesHeight(serif) + context.spToDp(SUBTITLE_LINE_HEIGHT)
    Row(
        modifier.fillMaxWidth().padding(start = WidgetPadding, end = if (action != null) 0.dp else WidgetPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            GlanceModifier.defaultWeight().clickable(onClick).padding(vertical = HeaderInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SerifText(title, serif, width, maxLines = lines)
            if (subtitled) FittingText(subtitles, WidgetType.small, width)
        }
        action?.invoke()
    }
}

@Composable
internal fun WidgetMessage(
    @DrawableRes icon: Int,
    title: String,
    onClick: Action,
    body: String? = null,
) {
    val size = LocalSize.current
    WidgetSurface(GlanceModifier.clickable(onClick)) {
        when {
            size.width < WidgetSizes.Narrow -> {
                CentredGlyph(icon, GlanceModifier.fillMaxSize().semantics { contentDescription = title })
            }

            size.height < MessageHeight -> {
                Row(
                    GlanceModifier.fillMaxSize().padding(horizontal = WidgetPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WidgetGlyph(icon)
                    Spacer(GlanceModifier.width(12.dp))
                    Text(title, style = WidgetType.body, maxLines = 2)
                }
            }

            else -> {
                val room = GlanceModifier.fillMaxHeight().padding(vertical = WidgetPadding)
                MessageColumn(icon, title, room, body.takeIf { size.height >= MessageWithBodyHeight })
            }
        }
    }
}

@Composable
internal fun MessageColumn(
    @DrawableRes icon: Int,
    title: String,
    modifier: GlanceModifier = GlanceModifier,
    body: String? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = WidgetPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetGlyph(icon)
        Spacer(GlanceModifier.height(8.dp))
        SerifText(title, Serif.CardTitle, LocalSize.current.width - WidgetPadding * 2, maxLines = 2, centred = true)
        if (body != null) {
            Spacer(GlanceModifier.height(4.dp))
            Text(body, style = WidgetType.small.copy(textAlign = TextAlign.Center), maxLines = 3)
        }
    }
}

internal object WidgetSizes {
    val Smallest = 40.dp
    val Narrow = 110.dp
    val Wide = 240.dp
    val Tall = 300.dp
}

internal val WidgetHeaderTop = 8.dp
internal val GlyphSize = 24.dp

private val LargeTitleWidth = 160.dp
private val HeaderInset = 4.dp
private const val SUBTITLE_LINE_HEIGHT = 20f
private val MessageHeight = 170.dp
private val MessageWithBodyHeight = 240.dp
