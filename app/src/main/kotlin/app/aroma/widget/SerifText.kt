package app.aroma.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LineHeightSpan
import android.util.TypedValue
import androidx.annotation.FontRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.unit.ColorProvider
import app.aroma.R
import app.aroma.ui.theme.TABULAR
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The app's serif roles (Type.kt) that the widgets use, in sp. */
internal enum class Serif(
    @param:FontRes val font: Int,
    val size: Float,
    val lineHeight: Float,
    val tabular: Boolean = false,
) {
    /** The lead meal where it has the room, as in Home's Today box. */
    Section(R.font.newsreader_subhead, 22f, 28f),

    /** A list's or the plan's name, as atop shopping mode. */
    BarTitle(R.font.newsreader_subhead, 20f, 24f),

    /** Recipe names in rows, and messages. */
    CardTitle(R.font.newsreader_text, 17f, 22f),

    /** Dates in a row of days, as in Home's week. */
    Figure(R.font.newsreader_text, 17f, 22f, tabular = true),

    /** Day numbers beside the plan, and counts. */
    Numeral(R.font.newsreader_display, 28f, 32f, tabular = true),
}

/**
 * [text] set in [serif] within [width], at most [maxLines] lines and ended with an ellipsis beyond. Launchers
 * inflate widgets where an app's fonts cannot load, so the words come as an image, tinted like text and as wide
 * as their longest line; screen readers read [text]. [inked] bounds the image by the glyphs themselves rather
 * than the line, so a figure centres in a circle by its looks.
 */
@Composable
internal fun SerifText(
    text: String,
    serif: Serif,
    width: Dp,
    modifier: GlanceModifier = GlanceModifier,
    color: ColorProvider = WidgetColors.onSurface,
    maxLines: Int = 1,
    centred: Boolean = false,
    inked: Boolean = false,
) {
    val context = LocalContext.current
    val words =
        remember(context, text, serif, width, maxLines, centred, inked) {
            Setting(context, serif, width, maxLines, centred).draw(text, inked)
        }
    Image(ImageProvider(words), contentDescription = text, colorFilter = ColorFilter.tint(color), modifier = modifier)
}

/** How many lines [text] takes in [serif] within [width], at most [maxLines]. */
internal fun Context.serifLines(text: String, serif: Serif, width: Dp, maxLines: Int): Int =
    Setting(this, serif, width, maxLines, centred = false).layout(text).lineCount

/** Height of [lines] lines of [serif] at the reader's text size, for working out how many lines fit. */
internal fun Context.linesHeight(serif: Serif, lines: Int = 1): Dp = spHeight(serif.lineHeight) * lines

/** [sp] in dp at the reader's text size, which grows sizes less the larger they are from Android 14. */
internal fun Context.spHeight(sp: Float): Dp {
    val metrics = resources.displayMetrics
    return (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / metrics.density).dp
}

/**
 * Lines balanced and hyphenated in the app's language, as Type.kt sets titles, each at the role's height with
 * its glyphs centred as in the app.
 */
private class Setting(
    context: Context,
    serif: Serif,
    width: Dp,
    private val maxLines: Int,
    private val centred: Boolean,
) {
    private val metrics = context.resources.displayMetrics
    private val room = (width.value * metrics.density).toInt().coerceAtLeast(1)
    private val lineHeight = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, serif.lineHeight, metrics).roundToInt()
    private val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(context, serif.font)
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, serif.size, metrics)
            textLocale = context.resources.configuration.locales[0]
            if (serif.tabular) fontFeatureSettings = TABULAR
        }

    @Suppress("WrongConstant") // Layout's strategy is LineBreaker's under its older name; lint asks for the one from Android 10.
    fun layout(text: String): Layout {
        val spanned = SpannableString(text).apply { setSpan(CentredLine(lineHeight), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) }
        return StaticLayout.Builder
            .obtain(spanned, 0, spanned.length, paint, room)
            .setAlignment(if (centred) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
            .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
            .build()
    }

    /** An alpha mask of [text] for the widget to tint. */
    fun draw(text: String, inked: Boolean): Bitmap {
        val layout = layout(text)
        val bounds = if (inked) ink(text, layout) else lines(text, layout)
        val bitmap = Bitmap.createBitmap(metrics, bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        Canvas(bitmap).apply {
            translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            layout.draw(this)
        }
        return bitmap
    }

    /**
     * From the start of the widest line to its end, and from the top of the first line to the foot of the last;
     * an accent rising above the first line or a tail below the last widens the bounds rather than being cut off.
     */
    private fun lines(text: String, layout: Layout): Rect {
        val last = layout.lineCount - 1
        var left = room.toFloat()
        var right = 0f
        for (line in 0..last) {
            left = min(left, layout.getLineLeft(line))
            right = max(right, layout.getLineRight(line))
        }
        if (layout.getEllipsisCount(last) > 0) {
            left = 0f
            right = room.toFloat()
        }
        // Room for a glyph reaching past its advance, such as the hook of a final "f".
        val overhang = ceil(paint.textSize * OVERHANG).toInt()
        val ink = Rect()
        paint.getTextBounds(text, layout.getLineStart(0), layout.getLineEnd(0), ink)
        val top = min(0, layout.getLineBaseline(0) + ink.top)
        paint.getTextBounds(text, layout.getLineStart(last), layout.getLineEnd(last), ink)
        val bottom = max(layout.height, layout.getLineBaseline(last) + ink.bottom)
        return Rect((left.toInt() - overhang).coerceAtLeast(0), top, min(ceil(right).toInt() + overhang, room), bottom)
    }

    /** The glyphs of a single line, with a pixel to spare for their soft edge. */
    private fun ink(text: String, layout: Layout): Rect {
        val ink = Rect()
        paint.getTextBounds(text, 0, layout.getLineEnd(0), ink)
        val start = layout.getLineLeft(0).toInt()
        val baseline = layout.getLineBaseline(0)
        return Rect(start + ink.left - 1, baseline + ink.top - 1, start + ink.right + 1, baseline + ink.bottom + 1)
    }
}

/** Gives every line [height], its glyphs centred within, as Type.kt's line height style does. */
private class CentredLine(private val height: Int) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence,
        start: Int,
        end: Int,
        spanstartv: Int,
        lineHeight: Int,
        fm: Paint.FontMetricsInt,
    ) {
        val extra = height - (fm.descent - fm.ascent)
        fm.ascent -= extra / 2
        fm.descent += extra - extra / 2
        fm.top = fm.ascent
        fm.bottom = fm.descent
    }
}

/** Of the text size; a serif's widest overhang stays well within. */
private const val OVERHANG = 0.08f
