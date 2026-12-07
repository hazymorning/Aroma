package app.aroma.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.util.TypedValue
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.color.ColorProviders
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.appContainer
import app.aroma.data.settings.ThemeMode
import app.aroma.data.settings.inAppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

/** Shows [content] in the widgets' look, from the first frame on and as it changes. */
internal suspend fun GlanceAppWidget.provideThemedContent(context: Context, content: @Composable () -> Unit): Nothing {
    val looks = context.appContainer.widgetLooks
    val first = looks.first()
    provideContent {
        val look by looks.collectAsState(first)
        WidgetTheme(look, content)
    }
}

/** A picker preview in the widgets' look. It keeps the look it starts with, as a preview that follows changes never finishes. */
internal suspend fun GlanceAppWidget.provideThemedPreview(context: Context, content: @Composable () -> Unit): Nothing {
    val look = context.appContainer.widgetLooks.first()
    provideContent { WidgetTheme(look, content) }
}

/** The app's colour roles (Theme.kt) that the widgets use, under the same names. */
internal data class WidgetPalette(
    val background: Color,
    val card: Color,
    val onSurface: Color,
    val onSurfaceVariant: Color,
    val primary: Color,
    val onPrimary: Color,
    val cta: Color,
    val onCta: Color,
    val outline: Color,
    val pressed: Color,
) {
    /** Packs the roles into Material slots for Glance's theme; [WidgetColors] maps them back. */
    fun scheme(): ColorScheme =
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            secondary = cta,
            onSecondary = onCta,
            secondaryContainer = pressed,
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
        cta = color(R.color.widget_cta),
        onCta = color(R.color.widget_on_cta),
        outline = color(R.color.widget_outline),
        pressed = color(R.color.widget_pressed),
    )
}

/** Only the accents come from the wallpaper, as in Theme.kt. */
@RequiresApi(Build.VERSION_CODES.S)
private fun wallpaperPalette(context: Context, dark: Boolean): WidgetPalette {
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    return aromaPalette(context, dark).copy(primary = scheme.primary)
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
    val cta: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.secondary
    val onCta: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.onSecondary
    val outline: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.outline
    val pressed: ColorProvider
        @Composable @ReadOnlyComposable
        get() = GlanceTheme.colors.secondaryContainer
}

/**
 * Type.kt's sans roles in the system's sans, as launchers allow no other fonts; [SerifText] sets the serif ones.
 * The system's sans runs wider than Instrument Sans, so items step down a size to fit one line in a two-cell widget.
 */
internal object WidgetType {
    /** Eyebrows such as "Tonight", group labels such as an aisle, and buttons. */
    val label: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)

    /** Item rows and message lines. */
    val body: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurface, fontSize = 14.sp)

    /** Secondary lines such as items left. */
    val small: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurfaceVariant, fontSize = 14.sp)

    /** Weekdays, and a meal's type and time under its name. */
    val meta: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = WidgetColors.onSurfaceVariant, fontSize = 13.sp)
}

/** A line of the 14 sp roles in the system's sans, in sp so it grows with the reader's text size. */
internal const val TEXT_LINE = 20f

/** Whether [text] fits one line of [width] in [style], measured in the system's sans as the launcher sets it. */
internal fun Context.fitsLine(text: String, style: TextStyle, width: Dp): Boolean {
    val size = style.fontSize ?: return true
    val metrics = resources.displayMetrics
    val paint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size.value, metrics)
            typeface = if (style.fontWeight == FontWeight.Medium) Typeface.create(MEDIUM, Typeface.NORMAL) else Typeface.DEFAULT
        }
    return paint.measureText(text) <= width.value * metrics.density
}

/** The family Glance sets medium text in. */
private const val MEDIUM = "sans-serif-medium"

/** The app's margin and Android's widget padding alike. */
internal val WidgetPadding = 16.dp

/** Minimum touch target. */
internal val TargetSize = 48.dp

/** Photos and soft fills, as on the app's cards. */
internal val CardCorner = 16.dp

internal val ThumbnailCorner = 12.dp
