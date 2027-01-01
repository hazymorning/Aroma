package app.aroma.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LightSigns
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.OnPhoto
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.oklch
import kotlin.math.abs

/**
 * The top of a page with a [picture] behind it from edge to edge and the [words] at its foot, between [top] and [bottom]. In
 * the dark the picture runs out into the page. By day it ends in round corners, as it always does on a [card], and what stands
 * on it is white. A greeting may stand on the top of it, too, down to [greetingEnd]. While there is nothing [pictured], the words
 * stand on the page as usual. While its page is [scrolled] away, the picture stays behind a little, and the words are gone before
 * the bar.
 */
@Composable
internal fun PictureHead(
    pictured: Boolean,
    height: Dp,
    top: Dp,
    bottom: Dp,
    picture: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    card: Boolean = false,
    greetingEnd: (() -> Int)? = null,
    scrolled: () -> Float = { 0f },
    words: @Composable BoxScope.() -> Unit,
) {
    val intoPage = AromaTheme.colors.isDark && !card
    val shape =
        when {
            card -> AromaTheme.shapes.large
            pictured -> headShape()
            else -> RectangleShape
        }
    Box(modifier.fillMaxWidth().heightIn(min = height).clip(shape), contentAlignment = Alignment.BottomCenter) {
        var wordsTop by remember { mutableFloatStateOf(0f) }
        var wordsHeight by remember { mutableIntStateOf(0) }
        val room =
            Modifier
                .fillMaxWidth()
                .padding(top = top, bottom = bottom)
                .onSizeChanged { wordsHeight = it.height }
                .onPlaced { wordsTop = it.positionInParent().y }
                .goneAbove(topBarInset() + HeadFade, HeadFade, scrolled) { wordsTop }
        Box(Modifier.matchParentSize().slowerThan(scrolled), content = picture)
        if (pictured) {
            Spacer(Modifier.matchParentSize().headShade(card, intoPage, greetingEnd, scrolled) { wordsHeight + bottom.toPx() })
            OnPhoto { Box(room, Alignment.BottomCenter, content = words) }
        } else {
            Box(room, Alignment.BottomCenter, content = words)
        }
    }
}

/** The photo of one dish. A dish without a photo has a glow of its own colour there. */
@Composable
internal fun PhotoHead(
    photo: Photo?,
    name: String,
    height: Dp,
    top: Dp,
    bottom: Dp,
    modifier: Modifier = Modifier,
    scrolled: () -> Float = { 0f },
    words: @Composable BoxScope.() -> Unit,
) = PictureHead(
    pictured = photo != null,
    height = height,
    top = top,
    bottom = bottom,
    modifier = modifier,
    scrolled = scrolled,
    picture = { HeadPicture(photo, name, pictured = photo != null, Modifier.matchParentSize(), LocalBelowStatusBar.current) },
    words = words,
)

/**
 * Among [pictured] dishes one without a photo has a darker ground, so that the white words can be read there, too. At the head
 * of a page [besideTabs] its glow has no edge there either.
 */
@Composable
internal fun HeadPicture(
    photo: Photo?,
    name: String,
    pictured: Boolean,
    modifier: Modifier = Modifier,
    besideTabs: Boolean = false,
) {
    when {
        photo != null -> DishImage(photo, name, PhotoSize.Full, modifier, lettered = false)
        pictured -> Spacer(modifier.background(oklch(0.4f, 0.06f, hueOf(name))))
        else -> Spacer(modifier.glow(name, besideTabs))
    }
}

/** The place of the photo while its page loads. It ends as the photo will. */
@Composable
internal fun HeadSkeleton(modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    Box(modifier) {
        Skeleton(Modifier.matchParentSize(), headShape())
        if (colors.isDark) {
            Spacer(
                Modifier.matchParentSize().background(Brush.verticalGradient(LOADING_CLEAR to Color.Transparent, 1f to colors.background)),
            )
        }
    }
}

/** How much of the place of a photo is grey before it runs out into the page. */
private const val LOADING_CLEAR = 0.28f

@Composable
private fun Modifier.slowerThan(scrolled: () -> Float): Modifier {
    if (reducedMotion()) return this
    return graphicsLayer { translationY = scrolled() * Motion.PARALLAX }
}

/**
 * What stands on a photo needs a darker ground: the words, which begin [words] above the foot, and at the top of a page the
 * greeting or the signs of the status bar, which stay there while the page is [scrolled]. All of it can be read on a white plate,
 * too, and between them the photo is as bright as it is.
 */
@Composable
private fun Modifier.headShade(
    card: Boolean,
    intoPage: Boolean,
    greetingEnd: (() -> Int)?,
    scrolled: () -> Float,
    words: Density.() -> Float,
): Modifier {
    val ground = if (intoPage) AromaTheme.colors.background else Color.Black
    val signs = pageTopInset()
    return drawWithCache {
        val below =
            Brush.verticalGradient(
                *wordShade(size.height, words(), (if (card) AboveOnCard else AboveWords).toPx(), ground, intoPage),
            )
        val above =
            if (card || (greetingEnd == null && signs == 0.dp)) {
                null
            } else {
                val from = if (greetingEnd == null) signs.toPx() else greetingEnd() + Space.s4.toPx()
                val end = from + BelowSigns.toPx()
                val dark = if (greetingEnd == null) UNDER_SIGNS else UNDER_GREETING
                val stops = TopStops.map { (at, share) -> lerp(from, end, at) / end to Color.Black.copy(alpha = dark * share) }
                Brush.verticalGradient(*stops.toTypedArray(), endY = end)
            }
        onDrawBehind {
            above?.let { translate(top = scrolled()) { drawRect(it) } }
            drawRect(below)
        }
    }
}

/** The stops of the shade on a picture of this [height], with [words] at its foot. It begins so far [above] them. */
internal fun wordShade(
    height: Float,
    words: Float,
    above: Float,
    ground: Color = Color.Black,
    intoPage: Boolean = false,
): Array<Pair<Float, Color>> {
    val first = (1f - words / height).coerceIn(0f, 1f)
    val from = (first - above / height).coerceAtLeast(0f)
    val onFirst = if (intoPage) 0.72f else 0.68f
    val onLast = if (intoPage) 1f else 0.78f
    val before = BeforeWords.map { (at, share) -> lerp(from, first, at) to share * onFirst }
    val behind = BehindWords.map { (at, share) -> lerp(first, 1f, at) to lerp(onFirst, onLast, share) }
    return (before + behind).map { (at, alpha) -> at to ground.copy(alpha = alpha) }.toTypedArray()
}

private val TopStops = listOf(0f to 0.92f, 0.15f to 0.83f, 0.3f to 0.67f, 0.45f to 0.46f, 0.6f to 0.26f, 0.8f to 0.08f, 1f to 0f)
private val BeforeWords = listOf(0f to 0f, 0.2f to 0.06f, 0.4f to 0.24f, 0.6f to 0.5f, 0.8f to 0.8f, 1f to 1f)
private val BehindWords = listOf(0.45f to 0.08f, 0.65f to 0.35f, 0.82f to 0.75f, 0.96f to 1f)

private const val UNDER_SIGNS = 0.48f
private const val UNDER_GREETING = 0.62f
private val BelowSigns = 120.dp
private val AboveWords = 140.dp
private val AboveOnCard = 104.dp

@Composable
private fun Modifier.glow(name: String, besideTabs: Boolean): Modifier {
    val hue = hueOf(name)
    val light = if (AromaTheme.colors.isDark) oklch(0.34f, 0.055f, hue) else oklch(0.92f, 0.035f, hue)
    val ground = AromaTheme.colors.background
    return drawWithCache {
        val glow = Brush.verticalGradient(GlowStops.map { light.copy(alpha = it) })
        val start = if (layoutDirection == LayoutDirection.Ltr) 0f else size.width
        val side = Brush.horizontalGradient(*ground.fading(), startX = start, endX = abs(start - GlowSide.toPx()))
        val top = Brush.verticalGradient(*ground.fading(), endY = HeadFade.toPx())
        onDrawBehind {
            drawRect(glow)
            if (besideTabs) {
                drawRect(side)
                drawRect(top)
            }
        }
    }
}

/** How far the glow fades out to the side of the tabs. */
private val GlowSide = 120.dp

private val GlowStops = listOf(1f, 0.82f, 0.5f, 0.18f, 0f)

/** By day the photo ends in round corners. Beside the tabs it begins below the status bar, so it has them at its top, too. */
@Composable
@ReadOnlyComposable
private fun headShape(): Shape {
    val atTop = if (LocalBelowStatusBar.current) HeadCorner else 0.dp
    val atFoot = if (AromaTheme.colors.isDark) 0.dp else HeadCorner
    return RoundedCornerShape(topStart = atTop, topEnd = atTop, bottomStart = atFoot, bottomEnd = atFoot)
}

private val HeadCorner = 36.dp

/** The part of the window a photo at the top of a page takes. In a tall window it is not much higher than wide. */
@Composable
@ReadOnlyComposable
internal fun headHeight(share: Float): Dp =
    LocalWindowInfo.current.containerDpSize.let { minOf(it.height * share, it.width * HIGHEST_PHOTO) }

private const val HIGHEST_PHOTO = 1.42f

/** Light signs in the status bar for as long as a photo lies behind them. Beside the tabs none does. */
@Composable
internal fun SignsOverPhoto(shown: Boolean) = LightSigns(status = if (shown && !LocalBelowStatusBar.current) true else null)

/**
 * Over a photo that scrolls away the page fades out below the bar only once the end of the photo comes near it, and is gone there
 * before the photo ends in it.
 */
internal fun Density.headBelow(photoEnd: Int?, bar: Dp): Float = if (photoEnd == null) 1f else headOf((bar + HeadFrom).toPx() - photoEnd)

private val HeadFrom = HeadFade + Motion.ScrollEdge + Space.s16

/** Where the end of the photo stands below the bar when the ground of the page takes its place there. */
internal val PhotoLeaves = HeadFrom - Motion.ScrollEdge / 2

/** The letters for the name of a dish at the top of a page. A name that needs a third line has smaller ones. */
@Composable
@ReadOnlyComposable
internal fun heroSizes(): List<TextStyle> = AromaTheme.type.let { listOf(it.hero, it.displaySmall, it.feature) }

internal const val HERO_LINES = 2
