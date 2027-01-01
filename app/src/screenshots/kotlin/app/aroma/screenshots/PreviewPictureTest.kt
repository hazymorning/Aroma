package app.aroma.screenshots

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.LocaleList
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.blue
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.graphics.set
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import app.aroma.data.settings.ThemeMode
import app.aroma.widget.ShoppingContent
import app.aroma.widget.TodayContent
import app.aroma.widget.WidgetLook
import app.aroma.widget.WidgetTheme
import app.aroma.widget.previewShoppingList
import app.aroma.widget.previewToday
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.math.roundToInt

/** Draws the two pictures in `drawable-nodpi` and `drawable-de-nodpi` that the widget picker shows before Android 12. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class PreviewPictureTest(private val look: Look) {
    @Test
    fun pictures() {
        RuntimeEnvironment.setQualifiers("${look.locale}-w700dp-h1000dp-notnight-xxhdpi")
        val context = ApplicationProvider.getApplicationContext<Context>()
        capture("today", DpSize(308.dp, 220.dp)) { TodayContent(previewToday(context)) }
        capture("shopping", DpSize(162.dp, 210.dp)) { ShoppingContent(previewShoppingList(context), emptySet(), onToggle = {}) }
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun capture(name: String, size: DpSize, content: @Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val density = activity.resources.displayMetrics.density
        val host = AppWidgetHostView(activity)
        val shown = WidgetLook(ThemeMode.System, wallpaperColors = false, languages = LocaleList.forLanguageTags(look.locale))
        val views = runBlocking { GlanceRemoteViews().compose(activity, size) { WidgetTheme(shown, content = content) }.remoteViews }
        host.addView(views.apply(activity, host))
        val frame = FrameLayout(activity)
        frame.addView(host, (size.width.value * density).roundToInt(), (size.height.value * density).roundToInt())
        activity.setContentView(frame, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        shadowOf(Looper.getMainLooper()).idle()
        host.lists().forEach { it.isVerticalScrollBarEnabled = false }
        frame.cutOut(look.file("preview_$name"))
    }

    /** Draws the view on black and on white. Where the two differ, such as at its round corners, the picture can be seen through. */
    private fun View.cutOut(file: String) {
        val (onBlack, onWhite) =
            listOf(Color.BLACK, Color.WHITE).map { ground ->
                setBackgroundColor(ground)
                captureRoboImage(file)
                BitmapFactory.decodeFile(file) ?: return
            }
        val picture = createBitmap(onBlack.width, onBlack.height)
        for (y in 0 until picture.height) {
            for (x in 0 until picture.width) {
                val dark = onBlack[x, y]
                val alpha = 255 - (onWhite[x, y].green - dark.green)
                if (alpha > 0) picture[x, y] = Color.argb(alpha, dark.red * 255 / alpha, dark.green * 255 / alpha, dark.blue * 255 / alpha)
            }
        }
        File(file).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun View.lists(): List<View> =
        if (this is AbsListView) {
            listOf(this)
        } else if (this is ViewGroup) {
            (0 until childCount).flatMap { getChildAt(it).lists() }
        } else {
            emptyList()
        }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("en", dark = false), Look("de", dark = false))
    }
}
