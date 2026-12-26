package app.aroma.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class AromaColors(
    val background: Color,
    val surface: Color,
    val surfaceInBox: Color,
    val surfacePressed: Color,
    val bar: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val accent: Color,
    val accentSoft: Color,
    val onInk: Color,
    val separator: Color,
    val shadow: Color,
    val scrim: Color,
    val error: Color,
    val isDark: Boolean,
) {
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

@Immutable
data class EmblemColors(val ornament: Color, val line: Color, val steam: List<Color>) {
    val disc = listOf(Color(0xFF7B8F81), Color(0xFF5E7064))
}

val LightEmblem = EmblemColors(ornament = Color(0xFFE6E1D8), line = Color(0xFFD6CEC1), steam = emptyList())

val DarkEmblem =
    EmblemColors(
        ornament = Color(0xFF3F3B36),
        line = Color(0xFF534D45),
        steam = listOf(Color(0xFFE6DFD1), Color(0xFFD6CDBC)),
    )
