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

/**
 * Every gap between elements comes from this scale.
 * Component sizes, like a button's height, are not gaps and live with their components.
 */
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

/** Shared by text and boxes, so a box's edge lines up with the text. */
val PageMargin: Dp = Space.s24

val BoxPadding: Dp = Space.s16

/** Between stacked boxes. */
val BoxGap: Dp = Space.s12

val SectionGap: Dp = Space.s40

val SectionTitleGap: Dp = Space.s12

/** From the status bar to a page's title. */
val HeaderTop: Dp = Space.s16

/** Below a pushed page's back button row, so its circle never touches the title. */
val NavigationGap: Dp = Space.s16

val SubtitleGap: Dp = Space.s4

/** From the small line above a title (e.g. "Heute Abend") to the title. */
val EyebrowGap: Dp = Space.s8

/** From a card's photo to the meta under it, as far as from a box's edge to its words. */
val CardCaptionTop: Dp = Space.s16

/** From a page header to its content. */
val HeaderGap: Dp = Space.s24

/** Scrolling content ends this far above any bar, so its last lines come to rest clear of the edge. */
val EndSpace: Dp = Space.s64

val GridColumnGap: Dp = Space.s16

/** Off the scale on purpose: cards carry meta and title under the photo and need a bit more than 24 dp. */
val GridRowGap: Dp = 28.dp

/** The column for text, boxes and forms. Wider windows centre it, so lines stay 45 to 75 characters long. */
val ReadingWidth: Dp = 600.dp

/** The widest a page gets, for grids and columns side by side; wider windows centre it. */
val PageMaxWidth: Dp = 1400.dp

/** Minimum tap area, however small the visible control. */
val TouchTarget: Dp = 48.dp

/** A photo or avatar leading a row. */
val ThumbnailSize: Dp = 56.dp

/** Minimum row heights; [twoLines] also applies to rows with a thumbnail. */
object RowHeight {
    val oneLine: Dp = 56.dp
    val twoLines: Dp = 72.dp
}

/** [meta] beside meta text, [control] in buttons and rows, [nav] in the navigation bar. */
object Glyph {
    val meta: Dp = 16.dp
    val control: Dp = 20.dp
    val nav: Dp = 24.dp
}

/** Corner radii. Buttons, pills, the search field and the stepper are fully round. */
object Radius {
    val box: Dp = 20.dp
    val cardImage: Dp = 14.dp
    val thumbnail: Dp = 12.dp
    val sheet: Dp = 28.dp
}

/**
 * Durations in ms: [EDGE] for edges and fades, [STATE] for state changes, [PAGE] for page changes.
 * Everything decelerates, springs never overshoot and nothing zooms.
 */
object Motion {
    const val EDGE = 150
    const val STATE = 250
    const val PAGE = 220

    /** A photo fading in over its placeholder. */
    const val IMAGE = 200

    /** One skeleton pulse, from 60 % to full opacity and back. */
    const val PULSE = 1200

    /** Scale of a pressed card or box. */
    const val PRESSED_SCALE = 0.98f

    val Decelerate: Easing = CubicBezierEasing(0f, 0f, 0.2f, 1f)

    /** For dragged content after release: keeps the finger's velocity and never overshoots. */
    val LetGo: AnimationSpec<Float> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    fun <T> edge() = tween<T>(EDGE, easing = Decelerate)

    fun <T> state(delayMillis: Int = 0) = tween<T>(STATE, delayMillis, Decelerate)

    fun <T> page() = tween<T>(PAGE, easing = Decelerate)

    /** Height of the fade under the status bar, shown only once content scrolls beneath it. */
    val ScrollEdge: Dp = Space.s16

    /** How far menus, snackbars and dialogs drift as they fade in. */
    val Drift: Dp = Space.s8

    /** How far a sheet follows the back gesture before release. */
    val SheetBack: Dp = Space.s48

    /** Delay before a skeleton fades in, so fast loads never flash one. */
    const val SKELETON_DELAY = 150

    /** Spring stiffnesses that settle in about [EDGE], [STATE] and a slow move's duration. */
    const val STIFFNESS_EDGE = 1500f
    const val STIFFNESS_STATE = 550f
    const val STIFFNESS_SLOW = 300f

    /** Roll offset of a changing figure, as a share of its line height, in the direction it counts. */
    const val ROLL = 0.4f

    /** For content replacing other content, like a button label, delayed so the two never blur. */
    fun <T> after() = tween<T>(EDGE, delayMillis = EDGE / 2, easing = Decelerate)

    /** Header photo scroll speed relative to the page. */
    const val PARALLAX = 0.5f

    /** Fraction of a swipe's distance the page follows while dragged. */
    const val SWIPE_PULL = 0.4f
}

/**
 * Non-bouncy springs for borrowed Material components, timed like [Motion]'s edges and state changes.
 * A dismissed sheet then glides off instead of vanishing in a few frames.
 */
object AromaMotionScheme : MotionScheme {
    override fun <T> defaultSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_STATE)

    override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_EDGE)

    override fun <T> slowSpatialSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_SLOW)

    override fun <T> defaultEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_STATE)

    override fun <T> fastEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_EDGE)

    override fun <T> slowEffectsSpec(): FiniteAnimationSpec<T> = settle(Motion.STIFFNESS_SLOW)

    private fun <T> settle(stiffness: Float): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, stiffness)
}
