package app.aroma.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/** Phone widget size for [columns] × [rows] cells, per Android's widget sizing guide. */
internal fun cells(columns: Int, rows: Int, landscape: Boolean = false): DpSize =
    if (landscape) DpSize((142 * columns - 15).dp, (66 * rows - 15).dp) else DpSize((73 * columns - 16).dp, (118 * rows - 16).dp)

/** The declared size Android 12+ lays the widget out at before stretching it to [size]. */
internal fun Set<DpSize>.shownAt(size: DpSize): DpSize = filter { it fitsIn size }.maxByOrNull { it.area } ?: minBy { it.area }

/** The declared size Glance picks per orientation before Android 12. */
internal fun Set<DpSize>.shownBefore12At(size: DpSize): DpSize =
    filter { it fitsIn size }.minByOrNull {
        val width = size.width.value - it.width.value
        val height = size.height.value - it.height.value
        width * width + height * height
    } ?: minBy { it.area }

/** Allows a dp of slack for rounding. */
private infix fun DpSize.fitsIn(size: DpSize) = ceil(size.width.value) + 1 > width.value && ceil(size.height.value) + 1 > height.value

private val DpSize.area: Float get() = width.value * height.value
