package app.aroma.feature.mealplan

import android.text.format.DateFormat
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.FollowTabBar
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemActions
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PlanSheet
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.weekday
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.abs

data class MealPlanDay(val date: LocalDate, val entries: List<MealPlanEntry>)

/** A week from Monday to Sunday. [weekItems] counts the ingredients of its recipes. */
data class MealPlanUiState(
    val today: LocalDate,
    val weekStart: LocalDate,
    val days: List<MealPlanDay> = emptyList(),
    val weekItems: Int? = null,
    /** A day tapped on Home, which the page brings into view. */
    val focus: LocalDate? = null,
    val pastOpen: Boolean = false,
) {
    val isLoading: Boolean get() = days.isEmpty()

    val weekEnd: LocalDate get() = weekStart.plusDays(6)

    val showsToday: Boolean get() = today in weekStart..weekEnd

    /** Each recipe once, however often it is planned. */
    val weekRecipeIds: List<String> get() = days.flatMap { day -> day.entries.mapNotNull { it.recipe?.id } }.distinct()

    /** The first day to come with nothing planned; only its place says what it is for. */
    val invitedDay: LocalDate? get() = days.firstOrNull { it.date >= today && it.entries.isEmpty() }?.date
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
    AnimatedContent(
        targetState = state,
        contentKey = { it.weekStart },
        transitionSpec = { weekTurn(forward = targetState.weekStart > initialState.weekStart) },
        modifier = Modifier.fillMaxSize(),
        label = "week",
    ) { week ->
        WeekPage(week, pageActions, inFront = transition.targetState == EnterExitState.Visible)
    }
    val held = state.days.firstNotNullOfOrNull { day -> day.entries.find { it.id == heldId } }
    if (held != null) HeldEntry(held, sheet, anchor, state.today, pageActions, onClose = { sheet = null })
    if (shoppingWeek) {
        val recipes = state.weekRecipeIds.size
        AromaAlertDialog(
            onDismiss = { shoppingWeek = false },
            title = stringResource(R.string.plan_week_ingredients),
            text = pluralStringResource(R.plurals.plan_shop_week_message, recipes, recipes),
            confirmLabel = stringResource(R.string.action_add),
            onConfirm = {
                shoppingWeek = false
                actions.onShopWeek()
            },
        )
    }
}

private fun weekTurn(forward: Boolean): ContentTransform {
    fun drift(width: Int) = if (forward) width / WEEK_DRIFT else -width / WEEK_DRIFT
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
        actions = entryActions(entry, actions),
        onDismiss = onClose,
        meta = { Text(day + SEPARATOR + mealLabel(entry.meal), style = AromaTheme.type.bodySmall) },
    )
    if (sheet == EntrySheet.Move) {
        PlanSheet(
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
    val wide = LocalWindowLayout.current.wide
    val top = with(LocalDensity.current) { WindowInsets.pageTop.getTop(this) + Motion.ScrollEdge.roundToPx() }
    FollowTabBar(list)
    LaunchedEffect(state.focus, state.isLoading, wide) {
        val day = state.focus
        if (day == null || state.isLoading || day !in state.weekStart..state.weekEnd) return@LaunchedEffect
        try {
            if (!wide) list.showDay(day, state, actions, top)
        } finally {
            actions.onFocusConsume()
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().turnsWeek(inFront, actions),
        ) {
            item(key = "header") { Header(state, actions, Modifier.pageColumn(if (wide) PageMaxWidth else ReadingWidth)) }
            if (wide) weekGrid(state, actions) else agenda(state, actions)
        }
        StatusBarEdge(scrolled = list::scrolledBeneath)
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
    return pointerInput(turnAt) {
        var dragged = 0f
        val springBack = { scope.launch { pull.animateTo(0f, Motion.LetGo) } }
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onDragEnd = {
                when {
                    dragged > turnAt -> current.onPreviousWeek()
                    dragged < -turnAt -> current.onNextWeek()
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

/** Subtitle like "23.–29. November · KW 48", with a way back when another week is shown. */
@Composable
private fun Header(state: MealPlanUiState, actions: MealPlanActions, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val range = remember(state.weekStart, locale) { formatRange(state.weekStart, state.weekEnd, locale) }
    // Counted as German calendars print the weeks, in every language.
    val week = stringResource(R.string.plan_week_number, state.weekStart.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR))
    LargeHeader(
        title = stringResource(R.string.nav_meal_plan),
        modifier = modifier.padding(bottom = HeaderGap),
        subtitle = {
            Column {
                Subtitle(range + SEPARATOR + week)
                if (!state.showsToday) TextAction(stringResource(R.string.plan_this_week), actions.onThisWeek)
            }
        },
    ) {
        if (LocalWindowLayout.current.wide && state.weekRecipeIds.isNotEmpty()) {
            SecondaryButton(stringResource(R.string.plan_week_ingredients), actions.onShopWeek, compact = true, icon = R.drawable.ic_basket)
            Spacer(Modifier.width(Space.s16))
        }
        IconButton(
            R.drawable.ic_chevron_left,
            stringResource(R.string.plan_previous_week),
            actions.onPreviousWeek,
            place = IconButtonPlace.Header,
        )
        IconButton(
            R.drawable.ic_chevron_right,
            stringResource(R.string.plan_next_week),
            actions.onNextWeek,
            place = IconButtonPlace.Header,
        )
    }
}

/** "23.–29. November" in German, "November 23–29" in American English; across months "30. Nov.–6. Dez.". */
private fun formatRange(start: LocalDate, end: LocalDate, locale: Locale): String {
    if (start.month != end.month) return "${writtenDate(start, "MMMd", locale)}–${writtenDate(end, "MMMd", locale)}"
    val day = DateFormat.getBestDateTimePattern(locale, "MMMMd").substringBefore(' ')
    return if (day.startsWith('d')) {
        "${start.format(DateTimeFormatter.ofPattern(day))}–${writtenDate(end, "MMMMd", locale)}"
    } else {
        "${writtenDate(start, "MMMMd", locale)}–${end.dayOfMonth}"
    }
}
