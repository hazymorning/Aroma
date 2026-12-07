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
import androidx.glance.layout.ContentScale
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
import app.aroma.AppContainer
import app.aroma.AromaApplication
import app.aroma.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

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
internal fun WidgetGlyph(
    @DrawableRes icon: Int,
    color: ColorProvider,
    size: Dp = GlyphSize,
) {
    Image(ImageProvider(icon), contentDescription = null, colorFilter = ColorFilter.tint(color), modifier = GlanceModifier.size(size))
}

/** Corners set through [modifier] only clip from Android 12 on. */
@Composable
internal fun WidgetPhoto(bitmap: Bitmap, modifier: GlanceModifier = GlanceModifier) {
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

/**
 * A widget's name in the serif, as a list's name atop shopping mode, smaller where an action leaves it little room,
 * and on a second line rather than cut short where the height allows. Under a name on one line goes the first of
 * [subtitles] that fits, so they run from the fullest to the shortest.
 */
@Composable
internal fun WidgetHeader(
    title: String,
    onClick: Action,
    modifier: GlanceModifier = GlanceModifier,
    subtitles: List<String> = emptyList(),
    action: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    // An action's target runs on to the widget's edge.
    val end = if (action != null) 0.dp else WidgetPadding
    val width = size.width - WidgetPadding - end - if (action != null) TargetSize else 0.dp
    val serif = if (width >= LargeTitleWidth) Serif.BarTitle else Serif.CardTitle
    val room = size.height - HeaderInset * 2
    val lines = context.serifLines(title, serif, width, maxLines = if (room >= context.linesHeight(serif, 2)) 2 else 1)
    val subtitle =
        subtitles
            .takeIf { lines == 1 && room >= context.linesHeight(serif) + context.spHeight(TEXT_LINE) }
            ?.let { all -> all.firstOrNull { context.fitsLine(it, WidgetType.small, width) } ?: all.lastOrNull() }
    Row(
        modifier.fillMaxWidth().padding(start = WidgetPadding, end = end),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            GlanceModifier.defaultWeight().clickable(onClick).padding(vertical = HeaderInset),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SerifText(title, serif, width, maxLines = lines)
            if (subtitle != null) Text(subtitle, style = WidgetType.small, maxLines = 1)
        }
        action?.invoke()
    }
}

/** Below this a widget's name takes the smaller serif, as two cells leave it little room beside an action. */
private val LargeTitleWidth = 160.dp

/** Above and below the header's words, so a name over its subtitle makes a touch target's height. */
private val HeaderInset = 4.dp

/** With the header's 48 dp, matches the app's 56 dp rows. */
internal val WidgetHeaderTop = 8.dp

/**
 * A bare glyph, as the app's header buttons, in line with the content's edge; the circle shows only while pressed.
 * Its target runs on to the widget's edge, which leaves the name beside it all the room there is.
 */
@Composable
internal fun AddButton(description: String, onClick: Action) {
    Box(
        GlanceModifier
            .size(TargetSize)
            .clickable(onClick, rippleOverride = R.drawable.widget_ripple_header)
            .semantics { contentDescription = description }
            .padding(end = WidgetPadding),
        contentAlignment = Alignment.CenterEnd,
    ) {
        WidgetGlyph(R.drawable.ic_add, WidgetColors.onSurface)
    }
}

@Composable
internal fun Check(checked: Boolean) {
    if (checked) {
        Box(GlanceModifier.size(GlyphSize).fill(WidgetColors.primary, R.drawable.widget_circle), contentAlignment = Alignment.Center) {
            WidgetGlyph(R.drawable.widget_check_mark, WidgetColors.onPrimary)
        }
    } else {
        WidgetGlyph(R.drawable.widget_check_off, WidgetColors.outline)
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
                    WidgetGlyph(icon, WidgetColors.onSurfaceVariant)
                }
            }

            size.height < MessageHeight -> {
                MessageLine(icon, title, GlanceModifier.fillMaxSize())
            }

            else -> {
                MessageColumn(icon, title, GlanceModifier.fillMaxHeight().padding(vertical = WidgetPadding)) {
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

/** An [icon] over a [title] in the serif, centred in the message's room, with what goes [below] after them. */
@Composable
internal fun MessageColumn(
    @DrawableRes icon: Int,
    title: String,
    modifier: GlanceModifier = GlanceModifier,
    below: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = WidgetPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WidgetGlyph(icon, WidgetColors.onSurfaceVariant)
        Spacer(GlanceModifier.height(8.dp))
        SerifText(title, Serif.CardTitle, LocalSize.current.width - WidgetPadding * 2, maxLines = 2, centred = true)
        below()
    }
}

@Composable
internal fun MessageLine(
    @DrawableRes icon: Int,
    text: String,
    modifier: GlanceModifier = GlanceModifier,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = WidgetPadding), verticalAlignment = Alignment.CenterVertically) {
        WidgetGlyph(icon, WidgetColors.onSurfaceVariant)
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
