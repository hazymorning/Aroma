package app.aroma.feature.mealplan

import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeadFade
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemActions
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PlanSheet
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.headOf
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.topBarInset
import app.aroma.ui.components.weekday
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.abs

data class MealPlanDay(val date: LocalDate, val entries: List<MealPlanEntry>)

/**
 * A week from Monday to Sunday. [toBuy] has the recipes that are still to come, each with the number of its ingredients,
 * and [onLists] those whose ingredients are on a shopping list already, each with the id of that list.
 */
data class MealPlanUiState(
    val today: LocalDate,
    val weekStart: LocalDate,
    val days: List<MealPlanDay> = emptyList(),
    val toBuy: Map<String, Int> = emptyMap(),
    val onLists: Map<String, String> = emptyMap(),
    /** A day tapped on Home, which the page brings into view. */
    val focus: LocalDate? = null,
    val pastOpen: Boolean = false,
) {
    val isLoading: Boolean get() = days.isEmpty()

    val weekEnd: LocalDate get() = weekStart.plusDays(6)

    val showsToday: Boolean get() = today in weekStart..weekEnd

    /** From today on: nobody shops for what has been eaten. */
    val cookingDays: List<MealPlanDay> get() = days.filter { day -> day.date >= today && day.entries.any { it.recipe != null } }

    /** Each recipe once, however often it is planned. */
    val recipesAhead: List<String> get() = cookingDays.flatMap { day -> day.entries.mapNotNull { it.recipe?.id } }.distinct()

    /** The recipes whose ingredients are not on a list yet. */
    val missing: List<String> get() = recipesAhead.filter { it in toBuy && it !in onLists }

    /** Nothing is planned, and there is still time to do so. */
    val isFree: Boolean get() = !isLoading && weekEnd >= today && days.all { it.entries.isEmpty() }
}

data class MealPlanActions(
    val onPreviousWeek: () -> Unit = {},
    val onNextWeek: () -> Unit = {},
    val onThisWeek: () -> Unit = {},
    val onFocusConsume: () -> Unit = {},
    val onOpenPast: () -> Unit = {},
    val onAdd: (LocalDate) -> Unit = {},
    val onOpenEntry: (MealPlanEntry) -> Unit = {},
    val onEntryMenu: (MealPlanEntry, IntRect?) -> Unit = { _, _ -> },
    val onStartMove: (MealPlanEntry) -> Unit = {},
    val onMoveEntry: (MealPlanEntry, LocalDate, Meal) -> Unit = { _, _, _ -> },
    val onRemoveEntry: (MealPlanEntry) -> Unit = {},
    val onShopEntry: (MealPlanEntry) -> Unit = {},
    val onShopWeek: () -> Unit = {},
    val onOpenList: () -> Unit = {},
)

private enum class EntrySheet { Actions, Move }

@Composable
internal fun MealPlanScreen(state: MealPlanUiState, actions: MealPlanActions) {
    var heldId by rememberSaveable { mutableStateOf<String?>(null) }
    var sheet by rememberSaveable { mutableStateOf<EntrySheet?>(null) }
    var anchor by remember { mutableStateOf<IntRect?>(null) }
    var shoppingWeek by rememberSaveable { mutableStateOf(false) }
    val pageActions =
        actions.copy(
            onEntryMenu = { entry, bounds ->
                heldId = entry.id
                anchor = bounds
                sheet = EntrySheet.Actions
            },
            onStartMove = { entry ->
                heldId = entry.id
                sheet = EntrySheet.Move
            },
            onShopWeek = { shoppingWeek = true },
        )
    val fromRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    AnimatedContent(
        targetState = state,
        contentKey = { it.weekStart },
        transitionSpec = { weekTurn(toTheLeft = (targetState.weekStart > initialState.weekStart) != fromRight) },
        modifier = Modifier.fillMaxSize(),
        label = "week",
    ) { week ->
        WeekPage(week, pageActions, inFront = transition.targetState == EnterExitState.Visible)
    }
    val held = state.days.firstNotNullOfOrNull { day -> day.entries.find { it.id == heldId } }
    if (held != null) HeldEntry(held, sheet, anchor, state.today, pageActions, onClose = { sheet = null })
    val recipes = state.missing.size
    if (shoppingWeek && recipes > 0) {
        AromaAlertDialog(
            onDismiss = { shoppingWeek = false },
            title = ingredientsTitle(state),
            text = pluralStringResource(R.plurals.plan_shop_week_message, recipes, recipes),
            confirmLabel = stringResource(R.string.action_add),
            onConfirm = {
                shoppingWeek = false
                actions.onShopWeek()
            },
        )
    }
}

private fun weekTurn(toTheLeft: Boolean): ContentTransform {
    fun drift(width: Int) = if (toTheLeft) width / WEEK_DRIFT else -width / WEEK_DRIFT
    val enter = slideInHorizontally(Motion.page()) { drift(it) } + fadeIn(Motion.page())
    val exit = slideOutHorizontally(Motion.page()) { -drift(it) } + fadeOut(Motion.edge())
    return enter togetherWith exit
}

private const val WEEK_DRIFT = 12

@Composable
private fun HeldEntry(
    entry: MealPlanEntry,
    sheet: EntrySheet?,
    anchor: IntRect?,
    today: LocalDate,
    actions: MealPlanActions,
    onClose: () -> Unit,
) {
    val day = weekday(entry.date, currentLocale())
    ItemActions(
        open = sheet == EntrySheet.Actions,
        title = entry.name,
        anchor = anchor,
        actions = entryActions(entry, today, actions),
        onDismiss = onClose,
        meta = { Text(day + SEPARATOR + mealLabel(entry.meal), style = AromaTheme.type.bodySmall) },
    )
    if (sheet == EntrySheet.Move) {
        PlanSheet(
            dish = entry.name,
            today = today,
            onPlan = { date, meal ->
                onClose()
                actions.onMoveEntry(entry, date, meal)
            },
            onDismiss = onClose,
            moved = entry,
        )
    }
}

@Composable
private fun WeekPage(state: MealPlanUiState, actions: MealPlanActions, inFront: Boolean) {
    val list = rememberLazyListState()
    val header = rememberHeaderState(list)
    val window = LocalWindowLayout.current
    val asked = remember { BringIntoViewRequester() }
    val top = with(LocalDensity.current) { (topBarInset() + HeadFade).roundToPx() }
    FollowTabBar(list)
    LaunchedEffect(state.focus, state.isLoading, window.twoPanes) {
        val day = state.focus
        if (day == null || state.isLoading || day !in state.weekStart..state.weekEnd) return@LaunchedEffect
        try {
            when {
                !window.twoPanes -> list.showDay(day, state, actions, top)
                !window.wide -> asked.bringIntoView()
            }
        } finally {
            actions.onFocusConsume()
        }
    }
    GlassPage(
        bars = {
            TopBar(weekName(state), header.collapsed, state = header, columnWidth = PageMaxWidth) {
                Turn(R.drawable.ic_chevron_left, R.string.plan_previous_week, actions.onPreviousWeek)
                Turn(R.drawable.ic_chevron_right, R.string.plan_next_week, actions.onNextWeek)
            }
        },
        foot = LocalBottomBarInset.current,
        head = { headOf(list.scrolledBeneath()) },
    ) {
        val width = LocalWindowInfo.current.containerDpSize.width
        val stacked = standsAbove(minOf(width, PageMaxWidth) / if (window.twoPanes) 2 else 1)
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().turnsWeek(inFront, actions),
        ) {
            item(key = "header") { Header(state, actions, header, Modifier.pageColumn(PageMaxWidth)) }
            when {
                window.wide -> weekGrid(state, actions)
                window.twoPanes -> weekInHalves(state, actions, stacked, asked)
                else -> agenda(state, actions, stacked)
            }
        }
    }
}

private suspend fun LazyListState.showDay(day: LocalDate, state: MealPlanUiState, actions: MealPlanActions, top: Int) {
    val past = day < state.today
    if (past) actions.onOpenPast()
    val line = state.agendaLines(pastOpen = past || state.pastOpen).indexOfFirst { it is AgendaLine.Day && it.day.date == day }
    if (line >= 0) animateScrollToItem(line + 1, -top)
}

@Composable
private fun Modifier.turnsWeek(inFront: Boolean, actions: MealPlanActions): Modifier {
    val turnAt = with(LocalDensity.current) { SwipeDistance.toPx() }
    val current by rememberUpdatedState(actions)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pull = remember { Animatable(0f) }
    LaunchedEffect(inFront) { if (inFront) pull.animateTo(0f, Motion.LetGo) }
    val fromRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(turnAt, fromRight) {
        var dragged = 0f
        val springBack = { scope.launch { pull.animateTo(0f, Motion.LetGo) } }
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onDragEnd = {
                val back = if (fromRight) -dragged else dragged
                when {
                    back > turnAt -> current.onPreviousWeek()
                    back < -turnAt -> current.onNextWeek()
                    else -> springBack()
                }
            },
            onDragCancel = { springBack() },
        ) { _, amount ->
            val short = abs(dragged) <= turnAt
            dragged += amount
            if (short && abs(dragged) > turnAt) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            scope.launch { pull.snapTo((dragged * Motion.SWIPE_PULL).coerceIn(-turnAt, turnAt)) }
        }
    }.graphicsLayer { translationX = pull.value }
}

private val SwipeDistance = 64.dp

@Composable
private fun Header(state: MealPlanUiState, actions: MealPlanActions, header: HeaderState, modifier: Modifier = Modifier) {
    LargeHeader(
        title = weekName(state),
        state = header,
        modifier = modifier.padding(bottom = HeaderGap),
        subtitle = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WeekDates(state, Modifier.weight(1f, fill = false))
                if (!state.showsToday) {
                    TextAction(stringResource(R.string.home_today), actions.onThisWeek, Modifier.padding(start = Space.s16), inline = true)
                }
            }
        },
    )
}

/** This week and its neighbours have a name. Any other goes by the number that German calendars print, in every language. */
@Composable
@ReadOnlyComposable
private fun weekName(state: MealPlanUiState): String =
    when (ChronoUnit.WEEKS.between(state.today.with(DayOfWeek.MONDAY), state.weekStart)) {
        -1L -> stringResource(R.string.plan_last_week)
        0L -> stringResource(R.string.home_this_week)
        1L -> stringResource(R.string.plan_next_week)
        else -> weekNumber(state)
    }

@Composable
@ReadOnlyComposable
private fun weekNumber(state: MealPlanUiState): String =
    stringResource(R.string.plan_week_number, state.weekStart.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))

/** With the number of the week, unless that is the title. On a narrow line the month is shorter, or the number is left out. */
@Composable
private fun WeekDates(state: MealPlanUiState, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val number = weekNumber(state).takeUnless { it == weekName(state) }
    val ways =
        remember(state.weekStart, number, locale) {
            val ranges = listOf("MMMM", "MMM").map { formatRange(state.weekStart, state.weekEnd, month = it, locale) }
            (if (number == null) emptyList() else ranges.map { it + SEPARATOR + number }) + ranges
        }
    val style = AromaTheme.type.subtitle
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown = remember(ways, style, measurer, room) { ways.firstOrNull { measurer.measure(it, style).size.width <= room } }
        Subtitle(shown ?: ways.last())
    }
}

@Composable
private fun Turn(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
) = IconButton(icon, stringResource(label), onClick, place = IconButtonPlace.Header)

/** "23.–29. November" in German, "November 23–29" in American English; across months always "30. Nov.–6. Dez.". */
private fun formatRange(start: LocalDate, end: LocalDate, month: String, locale: Locale): String {
    if (start.month != end.month) return "${writtenDate(start, "MMMd", locale)}–${writtenDate(end, "MMMd", locale)}"
    val day = DateFormat.getBestDateTimePattern(locale, "${month}d").substringBefore(' ')
    return if (day.startsWith('d')) {
        "${start.format(DateTimeFormatter.ofPattern(day))}–${writtenDate(end, "${month}d", locale)}"
    } else {
        "${writtenDate(start, "${month}d", locale)}–${end.dayOfMonth}"
    }
}
