package app.aroma.screenshots

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Bitmap
import android.os.LocaleList
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.annotation.LayoutRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.scale
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import app.aroma.R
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
import app.aroma.widget.previewShoppingList
import app.aroma.widget.previewToday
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
import kotlin.math.min
import kotlin.math.roundToInt

@RunWith(ParameterizedRobolectricTestRunner::class)
class WidgetScreenshotTest(private val look: Look) {
    private val sample = SampleData(look)

    private val entries =
        sample.mealPlan +
            listOf(
                MealPlanEntry("10", sample.today, Meal.Lunch, "", "", sample.recipes[2]),
                MealPlanEntry("11", sample.today, Meal.Dessert, "", "", sample.recipes[0]),
            )
    private val evening = sample.today.atTime(18, 0)
    private val afterDinner = sample.today.atTime(21, 30)

    @Before
    fun applyLook() {
        RuntimeEnvironment.setQualifiers("${look.locale}-w700dp-h1000dp-${if (look.dark) "night" else "notnight"}-xxhdpi")
        RuntimeEnvironment.setFontScale(look.fontScale)
    }

    @Test
    fun today() = TODAY_SIZES.forEach { (name, size) -> today(name, size, state(evening)) }

    @Test
    fun todayWithoutPhotos() {
        val state = state(evening).copy(nextPhoto = null, thumbnails = emptyMap())
        TODAY_KINDS.forEach { (name, size) -> today("${name}_no_photo", size, state) }
    }

    @Test
    fun todayAfterDinner() {
        TODAY_KINDS.forEach { (name, size) -> today("${name}_tomorrow", size, state(afterDinner)) }
        TODAY_KINDS.forEach { (name, size) -> today("${name}_note", size, state(evening.plusDays(3))) }
    }

    @Test
    fun todayEmpty() {
        val state = state(sample.today.atTime(9, 0), entries.filter { it.date != sample.today })
        TODAY_KINDS.forEach { (name, size) -> today("${name}_empty", size, state) }
    }

    @Test
    fun todayLongNames() {
        val planned =
            Extremes.recipes.mapIndexed { day, recipe ->
                MealPlanEntry("$day", sample.today.plusDays(day.toLong()), Meal.Dinner, "", "", recipe)
            }
        TODAY_KINDS.forEach { (name, size) -> today("${name}_long", size, state(evening, planned)) }
        TODAY_KINDS.forEach { (name, size) -> today("${name}_longest", size, state(evening.plusDays(1), planned)) }
    }

    @Test
    fun todayInOtherLooks() {
        today("tonight_wallpaper", WIDE, state(evening), wallpaperColors = true)
        RuntimeEnvironment.setFontScale(LARGE_TYPE)
        TODAY_KINDS.forEach { (name, size) -> today("${name}_large_type", size, state(evening)) }
    }

    @Test
    fun shopping() = SHOPPING_SIZES.forEach { (name, size) -> shopping(name, size, sample.shoppingList) }

    @Test
    fun shoppingStates() {
        val list = sample.shoppingList

        fun checked(which: (ShoppingItem) -> Boolean) = list.copy(items = list.items.map { it.copy(checked = which(it)) })
        val justChecked = list.items[1].id
        listOf("square" to SQUARE, "large" to LARGE).forEach { (name, size) ->
            shopping("${name}_lingering", size, checked { it.id == justChecked }, lingering = setOf(justChecked))
        }
        SHOPPING_KINDS.forEach { (name, size) ->
            shopping("${name}_done", size, checked { true })
            shopping("${name}_empty", size, list.copy(items = emptyList()))
            shopping("${name}_no_list", size, list = null)
            shopping("${name}_long", size, list.copy(name = "Einkaufen fürs lange Wochenende bei Oma"))
        }
    }

    @Test
    fun shoppingLongList() =
        listOf("square" to SQUARE, "square_three" to cells(3, 2), "large" to LARGE).forEach { (name, size) ->
            shopping("${name}_long_list", size, Extremes.longList)
        }

    @Test
    fun shoppingInOtherLooks() {
        shopping("large_wallpaper", LARGE, sample.shoppingList, wallpaperColors = true)
        RuntimeEnvironment.setFontScale(LARGE_TYPE)
        SHOPPING_KINDS.forEach { (name, size) -> shopping("${name}_large_type", size, sample.shoppingList) }
    }

    /** What the widget picker shows, in the layouts for Android 12 to 14 too. */
    @Test
    fun picker() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        today("picker", PICKED_TODAY, previewToday(context))
        shopping("picker", SQUARE, previewShoppingList(context))
        layout("today_picker_plain", PICKED_TODAY, R.layout.widget_today_preview)
        layout("shopping_picker_plain", SQUARE, R.layout.widget_shopping_preview)
        layout("shopping_picker_plain_narrow", DpSize(121.dp, 217.dp), R.layout.widget_shopping_preview)
    }

    @Test
    fun beforeThereIsAnythingToShow() {
        listOf("tile" to TILE, "banner" to BANNER, "tonight" to WIDE).forEach { (name, size) ->
            layout("loading_$name", size, R.layout.widget_loading)
            layout("error_$name", size, R.layout.widget_error)
        }
    }

    private fun state(at: LocalDateTime, planned: List<MealPlanEntry> = entries): TodayState {
        val plan = todayPlan(planned, at)
        val photo = plan.next?.recipe?.photo
        return TodayState(
            plan = plan,
            nextPhoto = photo?.let { widgetPhoto(it.id, PHOTO) },
            thumbnails = plan.photos.associateWith { widgetPhoto(it.id, THUMBNAIL) },
        )
    }

    private fun widgetPhoto(seed: String, side: Int): Bitmap {
        val photo = photo(seed, side)
        val scale = side / min(photo.width, photo.height).toFloat()
        return photo.scale((photo.width * scale).roundToInt(), (photo.height * scale).roundToInt())
    }

    private fun today(name: String, size: DpSize, state: TodayState, wallpaperColors: Boolean = false) =
        capture("today_$name", size, wallpaperColors) { TodayContent(state) }

    private fun shopping(
        name: String,
        size: DpSize,
        list: ShoppingList?,
        lingering: Set<String> = emptySet(),
        wallpaperColors: Boolean = false,
    ) = capture("shopping_$name", size, wallpaperColors) { ShoppingContent(list, lingering, onToggle = {}) }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun capture(name: String, size: DpSize, wallpaperColors: Boolean, content: @Composable () -> Unit) =
        capture(name, size) { activity ->
            val shown = WidgetLook(ThemeMode.System, wallpaperColors, languages = LocaleList.forLanguageTags(look.locale))
            runBlocking { GlanceRemoteViews().compose(activity, size) { WidgetTheme(shown, content = content) }.remoteViews }
        }

    private fun layout(
        name: String,
        size: DpSize,
        @LayoutRes layout: Int,
    ) = capture(name, size) { RemoteViews(it.packageName, layout) }

    private fun capture(name: String, size: DpSize, views: (ComponentActivity) -> RemoteViews) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val density = activity.resources.displayMetrics.density
        val margin = (MARGIN.value * density).roundToInt()
        val host = AppWidgetHostView(activity)
        host.addView(views(activity).apply(activity, host))
        val wallpaper = FrameLayout(activity).apply { setBackgroundColor(if (look.dark) DARK_WALLPAPER else LIGHT_WALLPAPER) }
        wallpaper.setPadding(margin, margin, margin, margin)
        wallpaper.addView(host, (size.width.value * density).roundToInt(), (size.height.value * density).roundToInt())
        activity.setContentView(wallpaper, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        shadowOf(Looper.getMainLooper()).idle()
        wallpaper.captureRoboImage(look.file("widget_$name"))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(Look("en", dark = false), Look("de", dark = true))

        private val MARGIN = 16.dp
        private const val LIGHT_WALLPAPER = 0xFF9FB3C8.toInt()
        private const val DARK_WALLPAPER = 0xFF2B3440.toInt()
        private const val LARGE_TYPE = 1.3f
        private const val PHOTO = 600
        private const val THUMBNAIL = 144

        private fun cells(columns: Int, rows: Int, landscape: Boolean = false) =
            if (landscape) DpSize((142 * columns + 17).dp, (66 * rows + 17).dp) else DpSize((73 * columns + 16).dp, (118 * rows + 16).dp)

        /** A launcher with small cells and wide gaps. */
        private fun smallCells(columns: Int, rows: Int, landscape: Boolean = false) =
            if (landscape) DpSize((142 * columns - 15).dp, (66 * rows - 15).dp) else DpSize((73 * columns - 16).dp, (118 * rows - 16).dp)

        private val TILE = cells(1, 1)
        private val LINE = cells(3, 1, landscape = true)
        private val BANNER = cells(2, 1)
        private val COVER = cells(2, 2)
        private val WIDE = cells(4, 2)
        private val WEEK = cells(4, 3)
        private val SQUARE = cells(2, 2)

        /** On a home screen with five columns. */
        private val NARROW_SQUARE = DpSize(137.dp, 245.dp)
        private val LARGE = cells(4, 3)
        private val PICKED_TODAY = DpSize(308.dp, 220.dp)

        private val TODAY_KINDS =
            listOf(
                "tile" to TILE,
                "line" to LINE,
                "banner" to BANNER,
                "cover" to COVER,
                "tonight" to WIDE,
                "week" to WEEK,
                "week_narrow" to cells(2, 3),
            )

        private val TODAY_SIZES =
            TODAY_KINDS +
                listOf(
                    "tile_landscape" to cells(1, 1, landscape = true),
                    "tile_small" to smallCells(1, 1),
                    "tile_landscape_small" to smallCells(1, 1, landscape = true),
                    "line_two" to cells(2, 1, landscape = true),
                    "line_small" to smallCells(4, 1, landscape = true),
                    "banner_three" to cells(3, 1),
                    "banner_small" to smallCells(2, 1),
                    "banner_three_small" to smallCells(3, 1),
                    "cover_three" to DpSize(235.dp, 288.dp),
                    "cover_small" to smallCells(2, 2),
                    "cover_three_small" to smallCells(3, 2),
                    "cover_landscape" to cells(1, 3, landscape = true),
                    "tonight_row" to cells(4, 1),
                    "tonight_row_small" to smallCells(4, 1),
                    "tonight_small" to smallCells(4, 2),
                    "tonight_landscape" to cells(4, 2, landscape = true),
                    "tonight_landscape_two" to cells(2, 2, landscape = true),
                    "week_small" to smallCells(4, 3),
                    "week_three" to cells(3, 3),
                    "week_large" to cells(5, 4),
                )

        private val SHOPPING_KINDS =
            listOf(
                "count" to TILE,
                "bar" to LINE,
                "bar_narrow" to BANNER,
                "square" to SQUARE,
                "square_narrow" to NARROW_SQUARE,
                "wide" to WIDE,
                "large" to LARGE,
            )

        private val SHOPPING_SIZES =
            SHOPPING_KINDS +
                listOf(
                    "count_landscape" to cells(1, 1, landscape = true),
                    "count_small" to smallCells(1, 1),
                    "count_landscape_small" to smallCells(1, 1, landscape = true),
                    "bar_row" to cells(4, 1),
                    "bar_two" to cells(2, 1, landscape = true),
                    "bar_small" to smallCells(4, 1, landscape = true),
                    "bar_low" to DpSize(260.dp, 60.dp),
                    "bar_three" to cells(3, 1),
                    "bar_narrow_small" to smallCells(2, 1),
                    "bar_three_small" to smallCells(3, 1),
                    "square_three" to cells(3, 2),
                    "square_small" to smallCells(2, 2),
                    "tall" to cells(2, 3),
                )
    }
}
