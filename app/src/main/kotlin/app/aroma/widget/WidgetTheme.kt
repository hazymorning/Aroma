package app.aroma.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.color.ColorProviders
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.data.settings.ThemeMode
import app.aroma.data.settings.inAppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The theme settings the widgets follow. */
internal data class WidgetLook(val mode: ThemeMode, val wallpaperColors: Boolean) {
    /** Day and night colours for the launcher to pick from, or a single set when the app forces one. */
    fun colors(context: Context): ColorProviders =
        when (mode) {
            ThemeMode.System -> ColorProviders(light = scheme(context, dark = false), dark = scheme(context, dark = true))
            ThemeMode.Light -> ColorProviders(scheme(context, dark = false))
            ThemeMode.Dark -> ColorProviders(scheme(context, dark = true))
        }

    private fun scheme(context: Context, dark: Boolean): ColorScheme = widgetPalette(context, dark, wallpaperColors).scheme()
}

internal val AppContainer.widgetLooks: Flow<WidgetLook>
    get() = settings.settings.map { WidgetLook(it.themeMode, it.dynamicColor) }.distinctUntilChanged()

/** Strings follow the language chosen in the app rather than the system's. */
@Composable
internal fun WidgetTheme(look: WidgetLook, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val localized = remember(context) { context.inAppLanguage() }
    val colors = remember(look, localized) { look.colors(localized) }
    CompositionLocalProvider(LocalContext provides localized) {
        GlanceTheme(colors = colors, content = content)
    }
}

/** The app's colour roles (Theme.kt) that the widgets use, under the same names. */
internal data class WidgetPalette(
    val background: Color,
    val card: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val selected: Color,
    val onSelected: Color,
    val cta: Color,
    val onCta: Color,
    val outline: Color,
) {
    /** Packs the roles into Material slots for Glance's theme; [WidgetColors] maps them back. */
    fun scheme(): ColorScheme =
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = selected,
            onPrimaryContainer = onSelected,
            secondary = cta,
            onSecondary = onCta,
            background = background,
            onBackground = onSurface,
            surface = background,
            onSurface = onSurface,
            surfaceVariant = card,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
        )
}

/** Wallpaper colours need Android 12; earlier versions get Aroma's own. */
internal fun widgetPalette(context: Context, dark: Boolean, wallpaperColors: Boolean): WidgetPalette =
    if (wallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) wallpaperPalette(context, dark) else aromaPalette(context, dark)

/** From res/values(-night)/widget_colors.xml, shared with the widgets' XML layouts. */
private fun aromaPalette(context: Context, dark: Boolean): WidgetPalette {
    val configuration =
        Configuration(context.resources.configuration).apply {
            val night = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
    val resources = context.createConfigurationContext(configuration)

    fun color(id: Int) = Color(resources.getColor(id))
    return WidgetPalette(
        background = color(R.color.widget_background),
        card = color(R.color.widget_card),
        onSurface = color(R.color.widget_on_surface),
        onSurfaceVariant = color(R.color.widget_on_surface_variant),
        primary = color(R.color.widget_primary),
        onPrimary = color(R.color.widget_on_primary),
        selected = color(R.color.widget_selected),
        onSelected = color(R.color.widget_on_selected),
        cta = color(R.color.widget_cta),
        onCta = color(R.color.widget_on_cta),
        outline = color(R.color.widget_outline),
    )
}

/** Only the accents come from the wallpaper, as in Theme.kt. */
@RequiresApi(Build.VERSION_CODES.S)
private fun wallpaperPalette(context: Context, dark: Boolean): WidgetPalette {
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return aromaPalette(context, dark).copy(primary = scheme.primary, selected = scheme.secondaryContainer)
}

/** [WidgetPalette] roles read back from Glance's Material slots. */
internal object WidgetColors {
    val background: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.background
    val card: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.surfaceVariant
    val onSurface: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onSurface
    val onSurfaceVariant: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onSurfaceVariant
    val primary: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.primary
    val onPrimary: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onPrimary
    val selected: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.primaryContainer
    val onSelected: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onPrimaryContainer
    val cta: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.secondary
    val onCta: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onSecondary
    val outline: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.outline
}

/**
 * Type.kt's roles in system fonts, since launchers cannot use the app's. The system serif runs larger, so it
 * sits a size below Newsreader, and items step down a size to fit one line in a two-cell widget.
 */
internal object WidgetType {
    /** List or plan name in a header. */
    val title: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)

    /** Recipe names and message titles. */
    val name: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 16.sp, fontFamily = FontFamily.Serif)

    /** The single-cell item count. */
    val large: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 22.sp)

    /** Item rows and message lines. */
    val body: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 14.sp)

    /** Secondary lines such as the meal type or items left. */
    val small: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurfaceVariant, fontSize = 14.sp)

    /** Buttons and group labels such as a day or an aisle. */
    val label: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

/** The app's margin and Android's widget padding alike. */
internal val WidgetPadding = 16.dp

/** Minimum touch target. */
internal val TargetSize = 48.dp

/** Photos and soft fills, as on the app's cards. */
internal val CardCorner = 16.dp

internal val ThumbnailCorner = 12.dp
