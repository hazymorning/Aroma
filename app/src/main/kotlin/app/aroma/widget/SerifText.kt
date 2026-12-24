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
import androidx.annotation.FontRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.core.content.res.ResourcesCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceTheme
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

internal enum class Serif(
    @param:FontRes val font: Int,
    val size: Float,
    val lineHeight: Float,
    val tabular: Boolean = false,
) {
    Section(R.font.newsreader_subhead, 22f, 28f),
    CardTitle(R.font.newsreader_text, 17f, 22f),
    Figure(R.font.newsreader_text, 17f, 22f, tabular = true),
    Numeral(R.font.newsreader_display, 28f, 32f, tabular = true),
}

@Composable
internal fun SerifText(
    text: String,
    serif: Serif,
    width: Dp,
    color: ColorProvider = GlanceTheme.colors.onSurface,
    maxLines: Int = 1,
    centred: Boolean = false,
    tight: Boolean = false,
) {
    val context = LocalContext.current
    val words =
        remember(context, text, serif, width, maxLines, centred, tight) {
            Typesetter(context, serif, width, maxLines, centred).draw(text, tight)
        }
    Image(ImageProvider(words), contentDescription = text, colorFilter = ColorFilter.tint(color))
}

internal fun Context.serifLines(text: String, serif: Serif, width: Dp, maxLines: Int): Int =
    Typesetter(this, serif, width, maxLines, centred = false).layout(text).lineCount

internal fun Context.linesHeight(serif: Serif, lines: Int = 1): Dp = spToDp(serif.lineHeight) * lines

private class Typesetter(
    context: Context,
    serif: Serif,
    width: Dp,
    private val maxLines: Int,
    private val centred: Boolean,
) {
    private val metrics = context.resources.displayMetrics
    private val room = (width.value * metrics.density).toInt().coerceAtLeast(1)
    private val lineHeight = context.spToPx(serif.lineHeight).roundToInt()
    private val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = ResourcesCompat.getFont(context, serif.font)
            textSize = context.spToPx(serif.size)
            textLocale = context.locale
            if (serif.tabular) fontFeatureSettings = TABULAR
        }

    @Suppress("WrongConstant")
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

    fun draw(text: String, tight: Boolean): Bitmap {
        val layout = layout(text)
        val bounds = if (tight) boundsOfGlyphs(text, layout) else boundsOfLines(text, layout)
        val bitmap = Bitmap.createBitmap(metrics, bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1), Bitmap.Config.ALPHA_8)
        Canvas(bitmap).apply {
            translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            layout.draw(this)
        }
        return bitmap
    }

    private fun boundsOfLines(text: String, layout: Layout): Rect {
        val lines = 0 until layout.lineCount
        val last = lines.last
        val cutShort = layout.getEllipsisCount(last) > 0
        val left = if (cutShort) 0 else lines.minOf(layout::getLineLeft).toInt()
        val right = if (cutShort) room else ceil(lines.maxOf(layout::getLineRight)).toInt()
        val overhang = ceil(paint.textSize * GLYPH_OVERHANG).toInt()
        val ink = Rect()
        paint.getTextBounds(text, layout.getLineStart(0), layout.getLineEnd(0), ink)
        val top = min(0, layout.getLineBaseline(0) + ink.top)
        paint.getTextBounds(text, layout.getLineStart(last), layout.getLineEnd(last), ink)
        val bottom = max(layout.height, layout.getLineBaseline(last) + ink.bottom)
        return Rect(max(left - overhang, 0), top, min(right + overhang, room), bottom)
    }

    private fun boundsOfGlyphs(text: String, layout: Layout): Rect {
        val ink = Rect()
        paint.getTextBounds(text, 0, layout.getLineEnd(0), ink)
        ink.offset(layout.getLineLeft(0).toInt(), layout.getLineBaseline(0))
        ink.inset(-1, -1)
        return ink
    }
}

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

private const val GLYPH_OVERHANG = 0.08f
