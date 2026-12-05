package app.aroma.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Two-colour palette: paper and ink, plus sage for amounts, links, progress and selection.
 * Any other colour comes from photos; red is reserved for errors.
 */
@Immutable
data class AromaColors(
    /** The page, behind the status bar too. */
    val background: Color,
    /** Boxes and tonal fills on the page. */
    val surface: Color,
    /** Tonal fills inside a box. */
    val surfaceInBox: Color,
    /** Pressed fills, skeletons, empty progress segments and off switches. */
    val surfacePressed: Color,
    /** Floating surfaces: bars, the collapsed header, sheets, dialogs and menus. */
    val bar: Color,
    /** Text, the primary button, icons in icon buttons. */
    val ink: Color,
    /** Secondary lines, meta and row icons. */
    val inkSecondary: Color,
    /** Past or disabled content, never anything important. */
    val inkTertiary: Color,
    /** Amounts, text actions, italic accents, progress, the bookmark ribbon. */
    val accent: Color,
    /** Selection fills such as the nav pill; content on it uses ink, never secondary ink. */
    val accentSoft: Color,
    /** Text and icons on [ink] and on [accent]. */
    val onInk: Color,
    /** The only divider: between rows of a grouped list in a box, inset to their text. */
    val separator: Color,
    val shadow: Color,
    /** The shade at the top of a photo. */
    val scrim: Color,
    /** Errors and permanent deletion. */
    val error: Color,
    val isDark: Boolean,
) {
    /** Control fill on bars and sheets; dark bars are a step lighter, so they take the in-box fill. */
    val surfaceOnBar: Color get() = if (isDark) surfaceInBox else surface
}

private val LightInk = Color(0xFF1F1D1A)
private val DarkInk = Color(0xFFEDE9E2)

val LightColors =
    AromaColors(
        background = Color(0xFFFBF9F7),
        surface = Color(0xFFF0EDE6),
        surfaceInBox = Color(0xFFFBF9F7),
        surfacePressed = Color(0xFFE6E1D8),
        bar = Color(0xFFFBF9F7),
        ink = LightInk,
        inkSecondary = Color(0xFF6B675F),
        // Dark enough for 3:1 contrast of open check rings and off switches.
        inkTertiary = Color(0xFF837E76),
        accent = Color(0xFF536258),
        accentSoft = Color(0xFFD6E1D7),
        onInk = Color(0xFFFBF9F7),
        separator = LightInk.copy(alpha = 0.08f),
        shadow = Color(0xFF3A2E22),
        scrim = Color(0xFF000000),
        error = Color(0xFFB3261E),
        isDark = false,
    )

val DarkColors =
    AromaColors(
        background = Color(0xFF171512),
        surface = Color(0xFF221F1B),
        surfaceInBox = Color(0xFF2C2925),
        surfacePressed = Color(0xFF36322D),
        bar = Color(0xFF221F1B),
        ink = DarkInk,
        inkSecondary = Color(0xFFA8A298),
        // Light enough for 3:1 contrast of an off switch on its track.
        inkTertiary = Color(0xFF837D76),
        accent = Color(0xFFBACBBE),
        accentSoft = Color(0xFF3A4A3F),
        onInk = Color(0xFF171512),
        separator = DarkInk.copy(alpha = 0.10f),
        shadow = Color(0xFF000000),
        scrim = Color(0xFF000000),
        error = Color(0xFFF2B8B5),
        isDark = true,
    )

/** "Colours from your wallpaper" replaces only the accents; paper and ink stay. */
fun AromaColors.withWallpaperAccent(scheme: ColorScheme): AromaColors =
    copy(accent = scheme.primary, accentSoft = scheme.secondaryContainer)

/** Maps every Material role, so borrowed Material components never fall back to default tints. */
internal fun AromaColors.toMaterial(): ColorScheme {
    val scheme = if (isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = accent,
        onPrimary = onInk,
        primaryContainer = accentSoft,
        onPrimaryContainer = ink,
        inversePrimary = accentSoft,
        secondary = inkSecondary,
        onSecondary = onInk,
        secondaryContainer = accentSoft,
        onSecondaryContainer = ink,
        tertiary = accent,
        onTertiary = onInk,
        tertiaryContainer = accentSoft,
        onTertiaryContainer = ink,
        background = background,
        onBackground = ink,
        surface = background,
        onSurface = ink,
        surfaceVariant = surface,
        onSurfaceVariant = inkSecondary,
        surfaceTint = Color.Transparent,
        inverseSurface = ink,
        inverseOnSurface = onInk,
        error = error,
        onError = onInk,
        errorContainer = surface,
        onErrorContainer = error,
        outline = inkTertiary,
        outlineVariant = separator,
        scrim = scrim,
        surfaceBright = background,
        surfaceDim = surfacePressed,
        surfaceContainerLowest = background,
        surfaceContainerLow = background,
        surfaceContainer = surface,
        surfaceContainerHigh = bar,
        surfaceContainerHighest = surfacePressed,
    )
}

/**
 * The settings emblem's own tones, which it keeps whatever the accent: strongest in the middle and
 * fading towards the page. Its mark takes the accent.
 */
@Immutable
data class EmblemColors(
    val engrave: Color,
    val sageLine: Color,
    val sageCentre: Color,
    val sageRim: Color,
    val sageFoot: Color,
    val sageTip: Color,
    val goldLine: Color,
    val goldFaint: Color,
    val goldFoot: Color,
    val goldTip: Color,
    val frameFill: Color,
    val frameLine: Color,
    val framePearl: Color,
)

val LightEmblem =
    EmblemColors(
        engrave = Color(0xFFDEE7DF),
        sageLine = Color(0xFF5F7265),
        sageCentre = Color(0xFFE4ECE5),
        sageRim = Color(0xFFD9E3DA),
        sageFoot = Color(0xFFCBD9CD),
        sageTip = Color(0xFFDEE8DF),
        goldLine = Color(0xFFB0935A),
        goldFaint = Color(0xFFCDBE9E),
        goldFoot = Color(0xFFEADDC2),
        goldTip = Color(0xFFF8F3EA),
        frameFill = Color(0xFFF4F0EA),
        frameLine = Color(0xFFDAD1C1),
        framePearl = Color(0xFFD2C7B3),
    )

val DarkEmblem =
    EmblemColors(
        engrave = Color(0xFF2A352E),
        sageLine = Color(0xFF8EA293),
        sageCentre = Color(0xFF2D3A32),
        sageRim = Color(0xFF27312B),
        sageFoot = Color(0xFF2E3B33),
        sageTip = Color(0xFF222B26),
        goldLine = Color(0xFFA38A55),
        goldFaint = Color(0xFF5C5038),
        goldFoot = Color(0xFF3A311F),
        goldTip = Color(0xFF1F1B15),
        frameFill = Color(0xFF1D1A16),
        frameLine = Color(0xFF35302A),
        framePearl = Color(0xFF3D372E),
    )
