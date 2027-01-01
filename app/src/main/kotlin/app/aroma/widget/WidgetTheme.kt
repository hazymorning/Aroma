package app.aroma.widget

import android.content.Context
import android.os.LocaleList
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.provideContent
import androidx.glance.color.ColorProviders
import androidx.glance.material3.ColorProviders
import androidx.glance.unit.ColorProvider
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

        // A launcher mixes black into a tint that is half transparent.
        fun Color.solid() = compositeOver(colors.sheet)
        return colors.toMaterial().copy(
            background = colors.sheet,
            onSurface = colors.ink.solid(),
            onSurfaceVariant = colors.inkSecondary.solid(),
            outline = colors.inkTertiary.solid(),
            surfaceVariant = colors.raised.solid(),
            primaryContainer = colors.button,
            onPrimaryContainer = colors.onButton,
        )
    }
}

// The app's names for its colours, in the places of Material's that a widget has for them.
internal val ColorProviders.ink: ColorProvider get() = onSurface
internal val ColorProviders.inkSecondary: ColorProvider get() = onSurfaceVariant
internal val ColorProviders.inkTertiary: ColorProvider get() = outline
internal val ColorProviders.raised: ColorProvider get() = surfaceVariant
internal val ColorProviders.button: ColorProvider get() = primaryContainer
internal val ColorProviders.onButton: ColorProvider get() = onPrimaryContainer

internal fun Context.widgetLooks(): Flow<WidgetLook> =
    appContainer.settings.settings
        .map { WidgetLook(it.themeMode, it.dynamicColor, inAppLanguage().resources.configuration.locales) }
        .distinctUntilChanged()

/** Words are in the language chosen in the app, not the phone's. */
@Composable
internal fun WidgetTheme(look: WidgetLook, isSample: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val localized =
        remember(context, look.languages) { context.inAppLanguage().let { if (isSample) SampleContext(it) else it } }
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
        WidgetTheme(look, content = content)
    }
}

internal suspend fun GlanceAppWidget.provideThemedPreview(context: Context, content: @Composable () -> Unit): Nothing {
    val look = context.widgetLooks().first()
    provideContent { WidgetTheme(look, isSample = true, content) }
}

internal val Context.locale: Locale get() = resources.configuration.locales[0]
