package app.aroma.screenshots

import android.appwidget.AppWidgetHostView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.LocaleList
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.data.settings.ThemeMode
import app.aroma.widget.ShoppingContent
import app.aroma.widget.TodayContent
import app.aroma.widget.TodayState
import app.aroma.widget.WidgetLook
import app.aroma.widget.WidgetTheme
import app.aroma.widget.todayPlan
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.LocalDateTime
import kotlin.math.roundToInt

@RunWith(ParameterizedRobolectricTestRunner::class)
class WidgetScreenshotTest(private val look: Look) {
    private val sample = SampleData(look)

    @Before
    fun applyLook() {
        RuntimeEnvironment.setQualifiers("${look.locale}-w600dp-h1000dp-${if (look.dark) "night" else "notnight"}-xxhdpi")
    }

    @Test
    fun today() {
        val entries =
            sample.mealPlan +
                listOf(
                    MealPlanEntry("10", sample.today, Meal.Lunch, "", "", sample.recipes[2]),
                    MealPlanEntry("11", sample.today, Meal.Dessert, "", "", sample.recipes[0]),
                )
        val thumbnails = entries.mapNotNull { it.recipe?.photo }.associateWith { widgetPhoto(it.id, THUMBNAIL) }

        fun state(at: LocalDateTime, photo: Bitmap?, planned: List<MealPlanEntry> = entries) =
            TodayState(todayPlan(planned, at), photo, thumbnails)
        val evening = sample.today.atTime(18, 0)
        val dinner = checkNotNull(todayPlan(entries, evening).next?.recipe)
        TODAY_SIZES.forEach { (name, size) -> today(name, size, state(evening, widgetPhoto(dinner.id, PHOTO))) }

        listOf("tile" to TILE, "banner" to BANNER, "cover" to COVER).forEach { (name, size) ->
            today("${name}_no_photo", size, state(evening, photo = null))
        }
        today("banner_bright", BANNER, state(evening, whitePlate(PHOTO)))
        today("cover_bright", COVER, state(evening, whitePlate(PHOTO)))

        val afterDinner = state(sample.today.atTime(21, 30), widgetPhoto("pancakes", PHOTO))
        today("tomorrow", WIDE, afterDinner)
        today("banner_tomorrow", BANNER, afterDinner)
        today("cover_tomorrow", COVER, afterDinner)

        val note = state(evening.plusDays(3), photo = null)
        today("tile_note", TILE, note)
        today("cover_note", COVER, note)

        val nothingToday = state(sample.today.atTime(9, 0), photo = null, planned = entries.filter { it.date != sample.today })
        today("empty_tile", TILE, nothingToday)
        today("empty_banner", BANNER, nothingToday)
        today("empty_cover", COVER, nothingToday)
        today("empty", WIDE, nothingToday)
        today("week_empty", cells(4, 3), nothingToday)
    }

    @Test
    fun shopping() {
        val list = sample.shoppingList
        SHOPPING_SIZES.forEach { (name, size) -> shopping(name, size, list) }

        fun checked(which: (ShoppingItem) -> Boolean) = list.copy(items = list.items.map { it.copy(checked = which(it)) })
        val justChecked = list.items[1].id
        shopping("lingering", TALL, checked { it.id == justChecked }, lingering = setOf(justChecked))
        shopping("done", SQUARE, checked { true })
        shopping("empty", SQUARE, list.copy(items = emptyList()))
        shopping("no_lists", BAR, list = null)
    }

    private fun today(name: String, size: DpSize, state: TodayState) = capture("today_$name", size) { TodayContent(state) }

    private fun shopping(name: String, size: DpSize, list: ShoppingList?, lingering: Set<String> = emptySet()) =
        capture("shopping_$name", size) { ShoppingContent(list, lingering, onToggle = {}) }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun capture(name: String, size: DpSize, content: @Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val views =
            runBlocking {
                val shown = WidgetLook(ThemeMode.System, wallpaperColors = false, languages = LocaleList.forLanguageTags(look.locale))
                GlanceRemoteViews().compose(activity, size) { WidgetTheme(shown, content) }.remoteViews
            }
        val density = activity.resources.displayMetrics.density
        val margin = (MARGIN.value * density).roundToInt()
        val host = AppWidgetHostView(activity)
        host.addView(views.apply(activity, host))
        val wallpaper = FrameLayout(activity).apply { setBackgroundColor(if (look.dark) DARK_WALLPAPER else LIGHT_WALLPAPER) }
        wallpaper.setPadding(margin, margin, margin, margin)
        wallpaper.addView(host, (size.width.value * density).roundToInt(), (size.height.value * density).roundToInt())
        activity.setContentView(wallpaper, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        shadowOf(Looper.getMainLooper()).idle()
        wallpaper.captureRoboImage(look.file("widget_$name"))
    }

    private fun widgetPhoto(seed: String, size: Int) = photo(seed, size, Bitmap.Config.RGB_565)

    private fun whitePlate(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xFFF1EDE4.toInt())
        val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        canvas.drawCircle(size * 0.5f, size * 0.55f, size * 0.46f, plate)
        val food = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3D9A4.toInt() }
        canvas.drawCircle(size * 0.5f, size * 0.42f, size * 0.16f, food)
        return bitmap
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("en", dark = false), Look("de", dark = true))

        private val MARGIN = 16.dp
        private const val LIGHT_WALLPAPER = 0xFF9FB3C8.toInt()
        private const val DARK_WALLPAPER = 0xFF2B3440.toInt()
        private const val PHOTO = 480
        private const val THUMBNAIL = 120

        private fun cells(columns: Int, rows: Int, landscape: Boolean = false) =
            if (landscape) DpSize((142 * columns - 15).dp, (66 * rows - 15).dp) else DpSize((73 * columns - 16).dp, (118 * rows - 16).dp)

        private val SQUARE = DpSize(150.dp, 190.dp)
        private val BAR = DpSize(260.dp, 60.dp)
        private val TALL = DpSize(300.dp, 400.dp)

        private val TILE = cells(1, 1)
        private val BANNER = cells(2, 1)
        private val COVER = cells(2, 2)
        private val WIDE = cells(4, 2)

        private val TODAY_SIZES =
            listOf(
                "tile" to TILE,
                "tile_landscape" to cells(1, 1, landscape = true),
                "tile_roomy" to DpSize(90.dp, 120.dp),
                "banner" to BANNER,
                "banner_landscape" to cells(2, 1, landscape = true),
                "banner_three" to cells(3, 1),
                "banner_roomy" to DpSize(196.dp, 120.dp),
                "row" to cells(4, 1),
                "line" to cells(4, 1, landscape = true),
                "cover" to COVER,
                "cover_three" to cells(3, 2),
                "cover_roomy" to DpSize(196.dp, 256.dp),
                "wide" to WIDE,
                "landscape_square" to cells(2, 2, landscape = true),
                "landscape" to cells(4, 2, landscape = true),
                "week" to cells(4, 3),
                "week_narrow" to cells(2, 3),
            )

        private val SHOPPING_SIZES =
            listOf(
                "count" to DpSize(70.dp, 90.dp),
                "bar" to BAR,
                "bar_landscape" to cells(4, 1, landscape = true),
                "small" to DpSize(150.dp, 110.dp),
                "two_by_two" to cells(2, 2),
                "square" to SQUARE,
                "wide" to DpSize(300.dp, 220.dp),
                "tall" to DpSize(150.dp, 400.dp),
                "large" to TALL,
            )
    }
}
