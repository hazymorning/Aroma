package app.aroma.ui.theme

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.luminance
import kotlin.math.cos
import kotlin.math.sin

/**
 * Black, white and what lies between. The only colour on a page is its [accent], and that one comes from the photo of the
 * dish the page is about. Without a dish it is the colour of the text.
 */
@Immutable
data class AromaColors(
    val background: Color,
    /** Solid, for what lies over a page: sheets, menus, dialogs, and rows that are held up. */
    val sheet: Color,
    /** On a page: cards, fields and quiet buttons. */
    val surface: Color,
    /** On one of these, for what can be pressed or is chosen there. */
    val raised: Color,
    val ink: Color,
    val inkSecondary: Color,
    /** For what is only a hint, and for empty circles. */
    val inkTertiary: Color,
    val accent: Color,
    val button: Color,
    val onButton: Color,
    /** Between rows. */
    val line: Color,
    /** Over a blurred page. */
    val glass: Color,
    /** The same on phones that can't blur. */
    val glassSolid: Color,
    val glassEdge: Color,
    /** Along the upper edge of a surface, as if light fell on it. */
    val highlight: Color,
    val shadow: Color,
    val scrim: Color,
    val error: Color,
    val isDark: Boolean,
    /** Colours from the wallpaper stay as they are, whatever the photo. */
    val fromWallpaper: Boolean = false,
)

val DarkColors =
    AromaColors(
        background = Color(0xFF0D0D0E),
        sheet = Color(0xFF1B1B1D),
        surface = Color.White.copy(alpha = 0.07f),
        raised = Color.White.copy(alpha = 0.12f),
        ink = Color.White.copy(alpha = 0.97f),
        inkSecondary = Color.White.copy(alpha = 0.64f),
        inkTertiary = Color.White.copy(alpha = 0.42f),
        accent = Color.White.copy(alpha = 0.97f),
        button = Color.White,
        onButton = Color(0xFF111112),
        line = Color.White.copy(alpha = 0.085f),
        glass = Color(0xFF262628).copy(alpha = 0.55f),
        glassSolid = Color(0xFF232325).copy(alpha = 0.95f),
        glassEdge = Color.White.copy(alpha = 0.11f),
        highlight = Color.White.copy(alpha = 0.09f),
        shadow = Color.Black,
        scrim = Color.Black,
        error = Color(0xFFFF8A80),
        isDark = true,
    )

val LightColors =
    AromaColors(
        background = Color(0xFFFAFAFA),
        sheet = Color(0xFFFFFFFF),
        surface = Color.Black.copy(alpha = 0.045f),
        raised = Color.Black.copy(alpha = 0.08f),
        ink = Color.Black.copy(alpha = 0.92f),
        inkSecondary = Color.Black.copy(alpha = 0.6f),
        inkTertiary = Color.Black.copy(alpha = 0.46f),
        accent = Color.Black.copy(alpha = 0.92f),
        button = Color(0xFF111112),
        onButton = Color.White,
        line = Color.Black.copy(alpha = 0.085f),
        glass = Color.White.copy(alpha = 0.68f),
        glassSolid = Color.White.copy(alpha = 0.95f),
        glassEdge = Color.Black.copy(alpha = 0.06f),
        highlight = Color.White.copy(alpha = 0.8f),
        shadow = Color.Black,
        scrim = Color.Black,
        error = Color(0xFFC62828),
        isDark = false,
    )

/** The mark of the app among its leaves, as it stands at the end of the settings. */
@Immutable
data class EmblemColors(val ornament: Color, val line: Color, val steam: List<Color>) {
    val disc = listOf(Color(0xFF7B8F81), Color(0xFF5E7064))
}

val LightEmblem = EmblemColors(ornament = Color(0xFFE6E6E7), line = Color(0xFFD5D5D7), steam = emptyList())

val DarkEmblem =
    EmblemColors(
        ornament = Color(0xFF414145),
        line = Color(0xFF58585C),
        steam = listOf(Color(0xFFEFEFF0), Color(0xFFD9D9DB)),
    )

/** The page of a dish: its accent has the [hue] of the food, and in the dark its ground a trace of it. */
internal fun AromaColors.of(hue: Float?): AromaColors {
    if (hue == null || fromWallpaper) return this
    val ground = if (isDark) oklch(DARK_GROUND, DARK_GROUND_CHROMA, hue) else background
    return copy(background = ground, accent = accentOn(ground, hue))
}

private fun AromaColors.accentOn(ground: Color, hue: Float): Color {
    if (isDark) return oklch(DARK_ACCENT, DARK_ACCENT_CHROMA, hue)
    return generateSequence(LIGHT_ACCENT) { it - STEP }
        .map { oklch(it, LIGHT_ACCENT_CHROMA, hue) }
        .first { contrast(ground, it) >= READABLE }
}

private fun contrast(light: Color, dark: Color) = (light.luminance() + 0.05f) / (dark.luminance() + 0.05f)

/** The same lightness looks equally light in every hue. */
internal fun oklch(lightness: Float, chroma: Float, hue: Float): Color {
    val angle = Math.toRadians(hue.toDouble())
    return Color(lightness, chroma * cos(angle).toFloat(), chroma * sin(angle).toFloat(), colorSpace = ColorSpaces.Oklab)
        .convert(ColorSpaces.Srgb)
}

private const val DARK_GROUND = 0.158f
private const val DARK_GROUND_CHROMA = 0.006f
private const val DARK_ACCENT = 0.85f
private const val DARK_ACCENT_CHROMA = 0.105f
private const val LIGHT_ACCENT = 0.58f
private const val LIGHT_ACCENT_CHROMA = 0.15f
private const val STEP = 0.01f
private const val READABLE = 5f

@RequiresApi(Build.VERSION_CODES.S)
internal fun AromaColors.from(wallpaper: ColorScheme): AromaColors =
    copy(
        background = if (isDark) wallpaper.surfaceContainerLowest else wallpaper.surface,
        sheet = if (isDark) wallpaper.surfaceContainer else wallpaper.surfaceContainerLowest,
        surface = wallpaper.primary.copy(alpha = if (isDark) 0.1f else 0.07f),
        raised = wallpaper.primary.copy(alpha = if (isDark) 0.18f else 0.13f),
        ink = wallpaper.onSurface,
        inkSecondary = wallpaper.onSurfaceVariant,
        inkTertiary = wallpaper.outline,
        accent = wallpaper.primary,
        button = wallpaper.primary,
        onButton = wallpaper.onPrimary,
        line = wallpaper.onSurface.copy(alpha = line.alpha),
        glass = wallpaper.surfaceContainerHigh.copy(alpha = glass.alpha),
        glassSolid = wallpaper.surfaceContainerHigh.copy(alpha = glassSolid.alpha),
        error = wallpaper.error,
        fromWallpaper = true,
    )

internal fun AromaColors.toMaterial(): ColorScheme =
    (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent,
        background = background,
        onBackground = ink,
        surface = background,
        onSurface = ink,
        onSurfaceVariant = inkSecondary,
        error = error,
    )
