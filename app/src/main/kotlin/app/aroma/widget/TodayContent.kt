package app.aroma.widget

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.todayMealLabel
import app.aroma.ui.theme.Glyph
import java.time.LocalDate

internal enum class TodayLayout {
    /** One cell. */
    Tile,

    /** A row in landscape. */
    Line,

    /** One or two rows, filled by the photo. */
    Cover,

    /** From three rows on, or with a lot of width: the photo and the days after it. */
    Week,
    ;

    companion object {
        private val LongRow = 440.dp

        /** Around the size the widget has when it is put down. */
        val previewSizes: Set<DpSize> =
            setOf(DpSize(240.dp, 180.dp), DpSize(276.dp, 220.dp), DpSize(308.dp, 240.dp), DpSize(344.dp, 260.dp))

        fun at(size: DpSize): TodayLayout =
            when {
                size.width < WidgetSizes.Narrow -> Tile
                size.height < WidgetSizes.Low -> if (size.width < WidgetSizes.Wide) Tile else Line
                size.height >= WidgetSizes.Tall || size.width >= LongRow -> Week
                else -> Cover
            }
    }
}

@Composable
internal fun TodayContent(state: TodayState) {
    when (TodayLayout.at(LocalSize.current)) {
        TodayLayout.Tile -> Tile(state)
        TodayLayout.Line -> Line(state)
        TodayLayout.Cover -> WidgetSurface { Cover(state, LocalSize.current, coverCorner(LocalContext.current)) }
        TodayLayout.Week -> WeekPage(state)
    }
}

/** From Android 12 on the widget itself rounds what fills it. */
private fun coverCorner(context: Context): Dp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.dp else context.widgetCorner

/** What the widget leads with: the next meal, or the day itself when nothing is planned. [labels] say when it is, the fullest first. */
private data class Lead(val labels: List<String>, val name: String, val dish: Dish?)

@Composable
@ReadOnlyComposable
private fun lead(state: TodayState): Lead {
    val context = LocalContext.current
    val plan = state.plan
    val day = context.getString(if (plan.showsToday) R.string.home_today else R.string.home_tomorrow)
    val meal = plan.next ?: return Lead(listOf(day), context.getString(R.string.plan_nothing_planned), dish = null)
    val label =
        if (plan.showsToday) {
            context.resources.todayMealLabel(meal.meal)
        } else {
            context.getString(R.string.widget_tomorrow_meal, context.getString(meal.meal.labelRes()))
        }
    val time = meal.recipe?.let(context.resources::recipeTime)
    return Lead(listOfNotNull(time?.let { "$label$SEPARATOR$it" }, label, day), meal.name, Dish(meal.name, state.nextPhoto))
}

@Composable
private fun Tile(state: TodayState) {
    val context = LocalContext.current
    val lead = lead(state)
    val described =
        when {
            lead.dish != null -> "${lead.labels.first()}, ${lead.name}"
            state.plan.showsToday -> context.getString(R.string.widget_today_empty)
            else -> context.getString(R.string.widget_tomorrow_empty)
        }
    WidgetSurface(GlanceModifier.clickable(open(state.plan)).semantics { contentDescription = described }) {
        if (lead.dish != null) {
            DishImage(lead.dish, LocalSize.current, coverCorner(context))
        } else {
            Box(GlanceModifier.fillMaxSize(), Alignment.Center) { WidgetGlyph(R.drawable.ic_calendar_add, GlanceTheme.colors.ink) }
        }
    }
}

@Composable
private fun Line(state: TodayState) {
    val size = LocalSize.current
    val lead = lead(state)
    val typesetter = rememberTypesetter()
    val side = size.height - PictureInset * 2
    val width = size.width - PictureInset - side - PictureGap - WidgetPadding
    val (label, name) =
        remember(typesetter, lead, size) {
            val type = typesetter.type
            val name = typesetter.set(AnnotatedString(lead.name), listOf(type.cardTitle, type.cardTitleSmall), width) { 1 }
            val label = typesetter.label(lead.labels, width)
            label.takeIf { it.height + name.height <= size.height - SmallInset } to name
        }
    WidgetSurface(GlanceModifier.clickable(open(state.plan))) {
        Row(GlanceModifier.fillMaxSize().padding(horizontal = PictureInset), verticalAlignment = Alignment.CenterVertically) {
            if (lead.dish != null) DishImage(lead.dish, DpSize(side, side), LocalContext.current.innerCorner) else PlusTile(side)
            Spacer(GlanceModifier.width(PictureGap))
            Column {
                label?.let { WordsImage(it, GlanceTheme.colors.inkSecondary) }
                WordsImage(name, GlanceTheme.colors.ink)
            }
        }
    }
}

/** The photo of what comes next. On it stands when it is, and what it is. */
@Composable
internal fun Cover(state: TodayState, size: DpSize, corner: Dp) {
    val lead = lead(state)
    val typesetter = rememberTypesetter()
    val inset = if (size.width < SmallCover) SmallCoverInset else WidgetPadding
    val (label, name) = remember(typesetter, lead, size) { typesetter.captionOn(size, lead, inset) }
    val colors = GlanceTheme.colors
    Box(GlanceModifier.size(size.width, size.height).clickable(open(state.plan))) {
        lead.dish?.let { DishImage(it, size, corner, words = label.height + name.height + inset - LineAir) }
        if (lead.dish == null) {
            Box(GlanceModifier.fillMaxSize().padding(top = inset, end = inset), Alignment.TopEnd) {
                Disc(colors.button, PlusDisc) { WidgetGlyph(R.drawable.ic_add, colors.onButton) }
            }
        }
        Box(GlanceModifier.fillMaxSize().padding(start = inset, bottom = inset - LineAir), Alignment.BottomStart) {
            Column {
                WordsImage(label, lead.dish?.let { ColorProvider(it.accent) } ?: colors.inkSecondary)
                WordsImage(name, if (lead.dish != null) ColorProvider(OnPicture.ink) else colors.ink)
            }
        }
    }
}

/** The name in the largest type in which it leaves room for the photo. */
private fun Typesetter.captionOn(size: DpSize, lead: Lead, inset: Dp): Pair<Words, Words> {
    val width = size.width - inset * 2
    val label = label(lead.labels, width)
    val room = size.height * WORDS_SHARE - label.height
    val styles =
        when {
            size.width >= WidgetSizes.Wide -> listOf(type.displaySmall, type.feature, type.section, type.cardTitle)
            size.width >= SmallCover -> listOf(type.feature, type.section, type.cardTitle, type.cardTitleSmall)
            else -> listOf(type.section, type.cardTitle, type.cardTitleSmall)
        }
    val name =
        set(AnnotatedString(lead.name), styles, width) { style ->
            linesIn(room, style).coerceIn(if (style == styles.last()) 1 else 0, if (style == styles.last()) 3 else 2)
        }
    return label to name
}

/** The fullest of the [labels] that fits on one line. */
internal fun Typesetter.label(labels: List<String>, width: Dp, style: TextStyle = type.label): Words =
    labels.firstNotNullOfOrNull { label -> set(label, style, width).takeIf { it.isWhole } } ?: set(labels.last(), style, width)

@Composable
internal fun PlusTile(side: Dp, modifier: GlanceModifier = GlanceModifier) {
    Box(modifier.size(side), Alignment.Center) {
        Disc(GlanceTheme.colors.raised, min(side, PlusDisc)) { WidgetGlyph(R.drawable.ic_add, GlanceTheme.colors.ink, Glyph.control) }
    }
}

@Composable
@ReadOnlyComposable
private fun open(plan: TodayPlan): Action = plan.next?.let { open(it) } ?: openPlan(plan.day.date)

@Composable
@ReadOnlyComposable
internal fun open(meal: MealPlanEntry): Action {
    val recipe = meal.recipe ?: return openPlan(meal.date)
    return actionStartActivity(LaunchRequest.Recipe(recipe.id).intent(LocalContext.current))
}

@Composable
@ReadOnlyComposable
internal fun openPlan(day: LocalDate): Action = actionStartActivity(LaunchRequest.MealPlan(day).intent(LocalContext.current))

/** How much of the photo the words may cover. */
private const val WORDS_SHARE = 0.68f

internal val PictureGap = 12.dp
private val SmallCover = 170.dp
private val SmallCoverInset = 12.dp
private val PlusDisc = 40.dp
