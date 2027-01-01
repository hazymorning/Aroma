package app.aroma.ui.theme

import android.content.Context
import android.graphics.Color.TRANSPARENT
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.intl.LocaleList
import app.aroma.data.settings.AppSettings
import app.aroma.data.settings.ThemeMode
import java.util.Locale

@Immutable
object AromaShapes {
    val mini = RoundedCornerShape(Radius.mini)
    val day = RoundedCornerShape(Radius.day)
    val tile = RoundedCornerShape(Radius.tile)
    val field = RoundedCornerShape(Radius.field)
    val thumbnail = RoundedCornerShape(Radius.thumbnail)
    val photo = RoundedCornerShape(Radius.photo)
    val card = RoundedCornerShape(Radius.card)
    val menu = RoundedCornerShape(Radius.menu)
    val large = RoundedCornerShape(Radius.large)
    val sheet = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet)
    val round = RoundedCornerShape(percent = 50)
}

val LocalAromaColors = staticCompositionLocalOf { LightColors }
private val LocalAromaTypography = staticCompositionLocalOf { AromaTypography(LightColors, LocaleList("de-DE")) }
private val LocalAromaShadows = staticCompositionLocalOf { AromaShadows(dark = false) }

/** What something stands on, where that is not the page. */
val LocalGround = staticCompositionLocalOf { Color.Unspecified }

object AromaTheme {
    val colors: AromaColors
        @Composable @ReadOnlyComposable
        get() = LocalAromaColors.current

    val type: AromaTypography
        @Composable @ReadOnlyComposable
        get() = LocalAromaTypography.current

    val shapes = AromaShapes

    val shadows: AromaShadows
        @Composable @ReadOnlyComposable
        get() = LocalAromaShadows.current

    val ground: Color
        @Composable @ReadOnlyComposable
        get() = LocalGround.current.takeOrElse { colors.background }
}

internal fun aromaColors(context: Context, dark: Boolean, dynamicColor: Boolean): AromaColors {
    val own = if (dark) DarkColors else LightColors
    if (!dynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return own
    val wallpaper = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return own.from(wallpaper)
}

@Composable
fun AromaTheme(darkTheme: Boolean, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val colors = aromaColors(LocalContext.current, darkTheme, dynamicColor)
    val locale = currentLocale()
    val type = remember(colors, locale) { AromaTypography(colors, textLocale(locale)) }
    val shadows = remember(darkTheme) { AromaShadows(darkTheme) }
    val window = rememberWindowLayout()
    MaterialTheme(
        colorScheme = colors.toMaterial(),
        motionScheme = AromaMotionScheme,
        typography = type.material,
    ) {
        CompositionLocalProvider(
            LocalAromaColors provides colors,
            LocalAromaTypography provides type,
            LocalAromaShadows provides shadows,
            LocalWindowLayout provides window,
            LocalContentColor provides colors.ink,
            LocalTextStyle provides type.body,
            LocalIndication provides PressTint,
            LocalRippleConfiguration provides null,
            content = content,
        )
    }
}

/** The same page in other [colors]. */
@Composable
internal fun Tinted(colors: AromaColors, content: @Composable () -> Unit) {
    val locale = currentLocale()
    val type = remember(colors, locale) { AromaTypography(colors, textLocale(locale)) }
    CompositionLocalProvider(
        LocalAromaColors provides colors,
        LocalAromaTypography provides type,
        LocalGround provides Color.Unspecified,
        LocalContentColor provides colors.ink,
        LocalTextStyle provides type.body,
        content = content,
    )
}

@Composable
internal fun ComponentActivity.AromaActivityTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark =
        when (settings.themeMode) {
            ThemeMode.System -> isSystemInDarkTheme()
            ThemeMode.Light -> false
            ThemeMode.Dark -> true
        }
    val wanted = Look(dark, settings.dynamicColor)
    var look by remember { mutableStateOf(wanted) }
    val fade = remember { LookFade() }
    LaunchedEffect(wanted) {
        if (wanted == look) return@LaunchedEffect
        val covered = fade.cover(window)
        look = wanted
        if (covered) fade.dissolve()
    }
    val bars = remember { SystemBars(window) }
    val shownDark = look.dark
    DisposableEffect(shownDark) {
        val style = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { shownDark }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
        bars.dark = shownDark
        onDispose { }
    }
    AromaTheme(darkTheme = look.dark, dynamicColor = look.wallpaper) {
        CompositionLocalProvider(LocalSystemBars provides bars) {
            Box(with(fade) { Modifier.fillMaxSize().overlay() }) { content() }
        }
    }
}

private data class Look(val dark: Boolean, val wallpaper: Boolean)

internal fun textLocale(locale: Locale): LocaleList =
    when (val tag = locale.toLanguageTag()) {
        "de" -> LocaleList("de-DE")
        "en" -> LocaleList("en-US")
        else -> LocaleList(tag)
    }
