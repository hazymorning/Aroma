package app.aroma.widget

import android.content.Context
import android.graphics.Paint
import android.os.LocaleList
import android.text.TextPaint
import android.util.TypedValue
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.aroma.appContainer
import app.aroma.data.settings.ThemeMode
import app.aroma.data.settings.inAppLanguage
import app.aroma.ui.theme.aromaColors
import app.aroma.ui.theme.toMaterial
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Locale

internal data class WidgetLook(val mode: ThemeMode, val wallpaperColors: Boolean, val languages: LocaleList) {
    fun colors(context: Context): ColorProviders =
        when (mode) {
            ThemeMode.System -> ColorProviders(light = scheme(context, dark = false), dark = scheme(context, dark = true))
            ThemeMode.Light -> ColorProviders(scheme(context, dark = false))
            ThemeMode.Dark -> ColorProviders(scheme(context, dark = true))
        }

    private fun scheme(context: Context, dark: Boolean): ColorScheme {
        val colors = aromaColors(context, dark, wallpaperColors)
        return colors.toMaterial().copy(
            onPrimary = colors.onInk,
            secondaryContainer = colors.surfacePressed,
            surfaceVariant = colors.surface,
            outline = colors.inkTertiary,
            inverseSurface = colors.ink,
            inverseOnSurface = colors.onInk,
        )
    }
}

internal fun Context.widgetLooks(): Flow<WidgetLook> =
    appContainer.settings.settings
        .map { WidgetLook(it.themeMode, it.dynamicColor, inAppLanguage().resources.configuration.locales) }
        .distinctUntilChanged()

/** Words are in the language chosen in the app, not the phone's. */
@Composable
internal fun WidgetTheme(look: WidgetLook, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val localized = remember(context, look.languages) { context.inAppLanguage() }
    val colors = remember(look, localized) { look.colors(localized) }
    CompositionLocalProvider(LocalContext provides localized) {
        GlanceTheme(colors = colors, content = content)
    }
}

internal suspend fun GlanceAppWidget.provideThemedContent(context: Context, content: @Composable () -> Unit): Nothing {
    val looks = context.widgetLooks()
    val first = looks.first()
    provideContent {
        val look by looks.collectAsState(first)
        WidgetTheme(look, content)
    }
}

internal suspend fun GlanceAppWidget.provideThemedPreview(context: Context, content: @Composable () -> Unit): Nothing {
    val look = context.widgetLooks().first()
    provideContent { WidgetTheme(look, content) }
}

internal object WidgetType {
    val label: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp, fontWeight = FontWeight.Medium)

    val body: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp)

    val small: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp)

    val meta: TextStyle
        @Composable @ReadOnlyComposable
        get() = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp)
}

internal val Context.locale: Locale get() = resources.configuration.locales[0]

internal fun Context.spToPx(sp: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)

internal fun Context.spToDp(sp: Float): Dp = (spToPx(sp) / resources.displayMetrics.density).dp

@Composable
internal fun FittingText(fullestFirst: List<String>, style: TextStyle, width: Dp) {
    val context = LocalContext.current
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.spToPx(checkNotNull(style.fontSize).value) }
    val room = width.value * context.resources.displayMetrics.density
    Text(fullestFirst.firstOrNull { paint.measureText(it) <= room } ?: fullestFirst.last(), style = style, maxLines = 1)
}

internal val WidgetPadding = 16.dp
internal val TargetSize = 48.dp
