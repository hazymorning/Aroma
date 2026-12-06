package app.aroma.widget

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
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
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

internal val Context.appContainer: AppContainer get() = (applicationContext as AromaApplication).container

/** Waits up to [FIRST_FRAME] for real content so the first frame is complete, else returns [loading]. */
internal suspend fun <T> Flow<T>.firstShown(loading: T): T =
    withContext(Dispatchers.IO) { withTimeoutOrNull(FIRST_FRAME) { first { it != loading } } ?: loading }

private val FIRST_FRAME = 3.seconds

/**
 * The widget background with the system's corners, also the view app launches animate from.
 * From Android 12 the corners clip the content too.
 */
@Composable
internal fun WidgetSurface(
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = WidgetColors.background,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize().appWidgetBackground().then(paper(color)), content = content)
}

private fun paper(color: ColorProvider): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        GlanceModifier.background(color).cornerRadius(android.R.dimen.system_app_widget_background_radius)
    } else {
        GlanceModifier.background(ImageProvider(R.drawable.widget_paper), colorFilter = ColorFilter.tint(color))
    }

@Composable
internal fun Glyph(
    @DrawableRes icon: Int,
    color: ColorProvider,
    size: Dp = GlyphSize,
) {
    Image(ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = GlanceModifier.size(size))
}

/** Corners set through [modifier] only clip from Android 12 on. */
@Composable
internal fun Photo(bitmap: Bitmap, modifier: GlanceModifier = GlanceModifier) {
    Image(ImageProvider(bitmap), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

/** Rounded fill from a tinted drawable, as cornerRadius needs Android 12. */
internal fun GlanceModifier.fill(
    color: ColorProvider,
    @DrawableRes shape: Int = R.drawable.widget_card,
): GlanceModifier = background(ImageProvider(shape), colorFilter = ColorFilter.tint(color))

/** A compact pill in a full-size target; a widget shows at most one. */
@Composable
internal fun FilledButton(text: String, onClick: Action) {
    Box(GlanceModifier.height(TargetSize).clickable(onClick), contentAlignment = Alignment.Center) {
        Box(
            GlanceModifier.height(CompactHeight).fill(WidgetColors.cta, R.drawable.widget_pill).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = text, style = WidgetType.label.copy(color = WidgetColors.onCta), maxLines = 1)
        }
    }
}

@Composable
internal fun WidgetHeader(
    title: String,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(start = WidgetPadding, end = if (action != null) ActionEdge else WidgetPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.defaultWeight().height(TargetSize).clickable(onClick), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = WidgetType.title, maxLines = 1)
            if (subtitle != null) Text(subtitle, style = WidgetType.small, maxLines = 1)
        }
        action?.invoke()
    }
}

/** With the header's 48 dp, matches the app's 56 dp rows. */
internal val HeaderTop = 8.dp

@Composable
internal fun AddButton(description: String, onClick: Action) {
    Box(
        GlanceModifier
            .size(TargetSize)
            .clickable(onClick, rippleOverride = R.drawable.widget_ripple_circle)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(GlanceModifier.size(CompactHeight).fill(WidgetColors.cta, R.drawable.widget_circle), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_add, WidgetColors.onCta, size = 20.dp)
        }
    }
}

@Composable
internal fun Check(checked: Boolean) {
    if (checked) {
        Box(GlanceModifier.size(GlyphSize).fill(WidgetColors.primary, R.drawable.widget_circle), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.widget_check_mark, WidgetColors.onPrimary)
        }
    } else {
        Glyph(R.drawable.widget_check_off, WidgetColors.outline)
    }
}

/**
 * Empty state; the whole widget runs [onClick], which [button] only labels where it fits.
 * Content grows with size, from the glyph alone up to title, button and [body].
 */
@Composable
internal fun WidgetMessage(
    @DrawableRes icon: Int,
    title: String,
    onClick: Action,
    body: String? = null,
    button: String? = null,
) {
    val size = LocalSize.current
    WidgetSurface(GlanceModifier.clickable(onClick)) {
        when {
            size.width < WidgetSizes.Narrow -> {
                Box(GlanceModifier.fillMaxSize().semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
                    Glyph(icon, WidgetColors.onSurfaceVariant)
                }
            }

            size.height < MessageHeight -> {
                MessageLine(icon, title, GlanceModifier.fillMaxSize())
            }

            else -> {
                Column(
                    GlanceModifier.fillMaxSize().padding(WidgetPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(icon, WidgetColors.onSurfaceVariant)
                    Spacer(GlanceModifier.height(8.dp))
                    Text(title, style = WidgetType.name.copy(textAlign = TextAlign.Center), maxLines = 2)
                    if (body != null && size.height >= MessageWithBodyHeight) {
                        Spacer(GlanceModifier.height(4.dp))
                        Text(body, style = WidgetType.small.copy(textAlign = TextAlign.Center), maxLines = 3)
                    }
                    if (button != null) {
                        Spacer(GlanceModifier.height(8.dp))
                        FilledButton(button, onClick)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MessageLine(
    @DrawableRes icon: Int,
    text: String,
    modifier: GlanceModifier = GlanceModifier,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, WidgetColors.onSurfaceVariant)
        Spacer(GlanceModifier.width(12.dp))
        Text(text, style = WidgetType.body, maxLines = 2)
    }
}

@Composable
internal fun LoadingOutline() {
    Column(GlanceModifier.fillMaxSize().padding(WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
        Box(GlanceModifier.height(OutlineLine).width(96.dp).fill(WidgetColors.card, R.drawable.widget_line)) {}
        Spacer(GlanceModifier.height(8.dp))
        Box(GlanceModifier.height(OutlineLine).fillMaxWidth().fill(WidgetColors.card, R.drawable.widget_line)) {}
    }
}

/**
 * Layout breakpoints set by what fits rather than by cell count, since launchers size cells differently.
 * A cell is about 73 dp wide and 118 dp high in portrait, half that height in landscape.
 */
internal object WidgetSizes {
    /** One cell in landscape, the smallest a widget gets. */
    val Smallest = 40.dp

    /** Narrower is a single cell, with room for a glyph and a number only. */
    val Narrow = 110.dp

    /** From here a photo fits beside a list. */
    val Wide = 240.dp

    /** Lower is a landscape row, with room for one or two lines of text. */
    val Low = 100.dp

    /** Three portrait rows: room for a header over a week of meals. */
    val Tall = 300.dp
}

private val GlyphSize = 24.dp

/** Matches the app's compact buttons and chips. */
private val CompactHeight = 36.dp

/** Matches the app's placeholder lines. */
private val OutlineLine = 12.dp

/** Fits the glyph, a two-line title and the button. */
private val MessageHeight = 170.dp

private val MessageWithBodyHeight = 240.dp

/** Aligns the button's circle, not its touch target, with the content edge. */
private val ActionEdge: Dp = WidgetPadding - (TargetSize - CompactHeight) / 2
