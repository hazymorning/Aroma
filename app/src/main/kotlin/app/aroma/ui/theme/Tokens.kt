package app.aroma.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.MotionScheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object Space {
    val s4: Dp = 4.dp
    val s8: Dp = 8.dp
    val s12: Dp = 12.dp
    val s16: Dp = 16.dp
    val s20: Dp = 20.dp
    val s24: Dp = 24.dp
    val s32: Dp = 32.dp
    val s40: Dp = 40.dp
    val s48: Dp = 48.dp
    val s64: Dp = 64.dp
}

val PageMargin: Dp = Space.s24

/** From the side of the window to what floats over a page. */
val BarMargin: Dp = Space.s16
val CardPadding: Dp = Space.s20
val SectionGap: Dp = 36.dp
val SectionTitleGap: Dp = 14.dp
val HeaderTop: Dp = Space.s12

val SubtitleGap: Dp = Space.s4
val HeaderGap: Dp = Space.s20
val EndSpace: Dp = Space.s64

val GridColumnGap: Dp = 14.dp
val GridRowGap: Dp = Space.s24
val ReadingWidth: Dp = 600.dp
val PageMaxWidth: Dp = 1600.dp
val TouchTarget: Dp = 48.dp
val ThumbnailSize: Dp = 76.dp

object RowHeight {
    val oneLine: Dp = 58.dp
}

object Glyph {
    val meta: Dp = 18.dp
    val control: Dp = 22.dp
    val nav: Dp = 24.dp
}

/** The larger a surface, the rounder its corners. */
object Radius {
    val mini: Dp = 9.dp
    val day: Dp = 12.dp
    val tile: Dp = 15.dp
    val field: Dp = 18.dp
    val thumbnail: Dp = 20.dp
    val photo: Dp = 26.dp
    val card: Dp = 28.dp
    val menu: Dp = 24.dp
    val large: Dp = 32.dp
    val sheet: Dp = 36.dp
}

object Motion {
    const val EDGE = 150
    const val STATE = 250
    const val PAGE = 220
    const val IMAGE = 200

    /** What stands in for something that loads waits for so long. Mostly that is there sooner, and nothing has to stand in for it. */
    const val LATE = 150L
    const val PULSE = 1200
    const val PRESSED_SCALE = 0.97f

    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)
    val LetGo: AnimationSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    fun <T> edge() = tween<T>(EDGE, easing = Decelerate)

    fun <T> state(delayMillis: Int = 0) = tween<T>(STATE, delayMillis, Decelerate)

    fun <T> page() = tween<T>(PAGE, easing = Decelerate)

    val ScrollEdge: Dp = Space.s32
    val Drift: Dp = Space.s8
    val SheetBack: Dp = Space.s48
    const val STIFFNESS_EDGE = 1500f
    const val STIFFNESS_STATE = 550f
    const val STIFFNESS_SLOW = 300f
    const val ROLL = 0.4f

    fun <T> after() = tween<T>(EDGE, delayMillis = EDGE / 2, easing = Decelerate)

    const val PARALLAX = 0.5f
    const val SWIPE_PULL = 0.4f
}

object AromaMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_STATE)

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_EDGE)

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_SLOW)

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_STATE)

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_EDGE)

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_SLOW)

    private fun <T> settle(stiffness: Float): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, stiffness)
}
