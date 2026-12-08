package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.feature.recipe.PlanSheet
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.CompactButtonReach
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.ItemActions
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.MEAL_PHOTO
import app.aroma.ui.components.MealCard
import app.aroma.ui.components.PressTint
import app.aroma.ui.components.RaiseTabBarOver
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.RowsInMotion
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.ScrollToTopFromTab
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.mealTypeLabel
import app.aroma.ui.components.menuAnchor
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressScale
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.components.rememberMenuAnchor
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.weekday
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.CardCaptionTop
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.util.Locale
import kotlin.math.abs

data class MealPlanDay(val date: LocalDate, val entries: List<MealPlanEntry>)

/** One Monday-to-Sunday week; [weekItems] is the ingredient count, null until known. */
data class MealPlanUiState(
    val today: LocalDate = LocalDate.now(),
    val weekStart: LocalDate = today,
    val days: List<MealPlanDay> = emptyList(),
    val weekItems: Int? = null,
    val isLoading: Boolean = true,
) {
    val weekEnd: LocalDate get() = weekStart.plusDays(6)

    val showsToday: Boolean get() = today in weekStart..weekEnd

    /** The recipes planned in the week, each once. */
    val weekRecipeIds: List<String> get() = days.flatMap { day -> day.entries.mapNotNull { it.recipe?.id } }.distinct()

    /** The first day to come with nothing planned; only its slot says what it is for. */
    val invitedDay: LocalDate? get() = days.firstOrNull { it.date >= today && it.entries.isEmpty() }?.date
}

data class MealPlanActions(
    val onPreviousWeek: () -> Unit = {},
    val onNextWeek: () -> Unit = {},
    val onThisWeek: () -> Unit = {},
    val onAdd: (LocalDate) -> Unit = {},
    val onOpenEntry: (MealPlanEntry) -> Unit = {},
    val onRemoveEntry: (MealPlanEntry) -> Unit = {},
    val onShopEntry: (MealPlanEntry) -> Unit = {},
    val onShopWeek: () -> Unit = {},
    val onMoveEntry: (MealPlanEntry, LocalDate, MealType) -> Unit = { _, _, _ -> },
)

/**
 * Week agenda, turned by swipe or the header arrows; past days fold into one line unless [pastOpen], and
 * [onOpenPast] asks to open them. [onFocusConsume] fires once [focus] is in view.
 */
@Composable
fun MealPlanScreen(
    state: MealPlanUiState,
    actions: MealPlanActions,
    modifier: Modifier = Modifier,
    focus: LocalDate? = null,
    onFocusConsume: () -> Unit = {},
    pastOpen: Boolean = false,
    onOpenPast: () -> Unit = {},
) {
    // By id, so the sheets survive rotation and close once their entry is gone.
    var actionsEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    // The entry a wider window shows its actions for, beside it, kept while that menu fades out.
    var menuEntryId by remember { mutableStateOf<String?>(null) }
    var entryAnchor by remember { mutableStateOf<IntRect?>(null) }
    var movingEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmShopping by rememberSaveable { mutableStateOf(false) }
    // The week follows the finger damped, ticks at the threshold and springs back if released short of it.
    val swipeDistance = with(LocalDensity.current) { SwipeDistance.toPx() }
    val previousWeek by rememberUpdatedState(actions.onPreviousWeek)
    val nextWeek by rememberUpdatedState(actions.onNextWeek)
    val shownWeek by rememberUpdatedState(state.weekStart)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pull = remember { WeekPull() }
    Box(modifier.fillMaxSize()) {
        val quiet = reducedMotion()
        AnimatedContent(
            targetState = state,
            contentKey = { it.weekStart },
            transitionSpec = {
                val forward = targetState.weekStart > initialState.weekStart
                if (quiet) {
                    fadeIn(Motion.edge()) togetherWith fadeOut(Motion.edge())
                } else {
                    val enter =
                        slideInHorizontally(Motion.page()) { if (forward) it / WEEK_SLIDE else -it / WEEK_SLIDE } + fadeIn(Motion.page())
                    val exit =
                        slideOutHorizontally(Motion.page()) { if (forward) -it / WEEK_SLIDE else it / WEEK_SLIDE } + fadeOut(Motion.edge())
                    enter togetherWith exit
                }
            },
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(swipeDistance) {
                        var dragged = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragged = 0f
                                pull.start(shownWeek)
                            },
                            onDragEnd = {
                                if (abs(dragged) > swipeDistance) {
                                    if (dragged < 0) {
                                        nextWeek()
                                    } else {
                                        previousWeek()
                                    }
                                    pull.settling = scope.launch { pull.leave() }
                                } else {
                                    pull.settling = scope.launch { pull.springBack() }
                                }
                            },
                            onDragCancel = { pull.settling = scope.launch { pull.springBack() } },
                        ) { _, amount ->
                            val armed = abs(dragged) > swipeDistance
                            dragged += amount
                            if (!armed &&
                                abs(dragged) > swipeDistance
                            ) {
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }
                            pull.follow(dragged, swipeDistance)
                        }
                    },
            label = "week",
        ) { week ->
            WeekPage(
                week,
                actions,
                focus,
                onFocusConsume,
                pastOpen,
                onOpenPast,
                onEntryMenu = { entry, anchor ->
                    actionsEntryId = entry.id
                    menuEntryId = entry.id
                    entryAnchor = anchor
                },
                onShopWeek = { confirmShopping = true },
                pulled = { pull.offsetOf(week.weekStart) },
            )
        }
    }
    // A menu beside the entry keeps it while it fades out; only the open entry is saved across rotation.
    val actionsEntry = state.entry(actionsEntryId)
    val entry = actionsEntry ?: state.entry(menuEntryId)
    if (entry != null) {
        val locale = currentLocale()
        ItemActions(
            open = actionsEntry != null,
            title = entry.recipe?.name ?: entry.title,
            anchor = entryAnchor,
            actions =
                listOfNotNull(
                    ItemAction(R.drawable.ic_basket_add, stringResource(R.string.recipe_add_to_list)) {
                        actions.onShopEntry(entry)
                    }.takeIf { entry.recipe != null },
                    ItemAction(R.drawable.ic_plan, stringResource(R.string.plan_move)) { movingEntryId = entry.id },
                    ItemAction(R.drawable.ic_delete, stringResource(R.string.plan_remove), destructive = true) {
                        actions.onRemoveEntry(entry)
                    },
                ),
            onDismiss = { actionsEntryId = null },
            meta = { Text("${weekday(entry.date, locale)}$SEPARATOR${mealTypeLabel(entry.type)}", style = AromaTheme.type.bodySmall) },
        )
    }
    val movingEntry = state.entry(movingEntryId)
    if (movingEntry != null) {
        PlanSheet(
            today = state.today,
            title = stringResource(R.string.plan_move),
            actionLabel = stringResource(R.string.plan_move),
            day = movingEntry.date,
            type = movingEntry.type,
            onPlan = { date, type ->
                movingEntryId = null
                actions.onMoveEntry(movingEntry, date, type)
            },
            onDismiss = { movingEntryId = null },
        )
    }
    if (confirmShopping) {
        val recipes = state.weekRecipeIds.size
        AromaAlertDialog(
            onDismiss = { confirmShopping = false },
            title = stringResource(R.string.plan_week_ingredients),
            text = pluralStringResource(R.plurals.plan_shop_week_message, recipes, recipes),
            confirmLabel = stringResource(R.string.plan_shop_week_confirm),
            onConfirm = {
                confirmShopping = false
                actions.onShopWeek()
            },
            dismissLabel = stringResource(R.string.action_cancel),
        )
    }
}

/** Drift as a fraction of the width (1/12), enough to show which way the week turned. */
private const val WEEK_SLIDE = 12

/** Swipe distance that turns the week. */
private val SwipeDistance = 64.dp

/** Offset of the week a swipe began on, damped by [Motion.SWIPE_PULL] and capped at the turn distance. */
@Stable
private class WeekPull {
    private var week by mutableStateOf<LocalDate?>(null)
    private var offset by mutableFloatStateOf(0f)

    /** The release animation, cancelled by the next touch. */
    var settling: Job? = null

    fun offsetOf(shown: LocalDate): Float = if (shown == week) offset else 0f

    fun start(shown: LocalDate) {
        settling?.cancel()
        week = shown
        offset = 0f
    }

    fun follow(dragged: Float, most: Float) {
        offset = (dragged * Motion.SWIPE_PULL).coerceIn(-most, most)
    }

    suspend fun springBack() = animate(offset, 0f, animationSpec = Motion.LetGo) { value, _ -> offset = value }

    /** The old week keeps its offset while it fades out and is reset after the page transition. */
    suspend fun leave() {
        delay(Motion.PAGE.toLong())
        offset = 0f
        week = null
    }
}

@Composable
private fun WeekPage(
    state: MealPlanUiState,
    actions: MealPlanActions,
    focus: LocalDate?,
    onFocusConsume: () -> Unit,
    pastOpen: Boolean,
    onOpenPast: () -> Unit,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    onShopWeek: () -> Unit,
    pulled: () -> Float,
) {
    val listState = rememberLazyListState()
    ScrollToTopFromTab(listState)
    RaiseTabBarOver(listState)
    val bygone = if (state.showsToday) state.days.filter { it.date < state.today } else emptyList()
    // A past day of this week with nothing on it is left out: there is nothing to look back on, and no more to plan.
    val emptyPast = bygone.filter { it.entries.isEmpty() }.toSet()
    val past = bygone - emptyPast
    val folded = past.size >= FOLD_FROM && !pastOpen
    val unfolded = state.days - emptyPast
    val shown = if (folded) unfolded - past.toSet() else unfolded
    val focused by rememberUpdatedState(onFocusConsume)
    val openPast by rememberUpdatedState(onOpenPast)
    // From 1200 dp the whole week stands side by side, every day in view.
    val wide = LocalWindowLayout.current.wide
    LaunchedEffect(focus, state.isLoading, state.weekStart, wide) {
        val day = focus ?: return@LaunchedEffect
        if (state.isLoading || day !in state.weekStart..state.weekEnd) return@LaunchedEffect
        if (wide) {
            focused()
            return@LaunchedEffect
        }
        if (day < state.today) openPast()
        val stays = day >= state.today && folded
        shownIndex(if (stays) shown else unfolded, day, folded = stays)?.let { listState.animateScrollToItem(it) }
        focused()
    }
    // Inside the week page, so the status bar edge moves with the week.
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationX = pulled() },
        ) {
            item(key = "header") {
                Header(
                    state,
                    actions,
                    Modifier.pageColumn(if (wide) PageMaxWidth else ReadingWidth),
                    onShopWeek = onShopWeek.takeIf { wide && state.weekRecipeIds.isNotEmpty() },
                )
            }
            if (wide) {
                weekGrid(state, actions, onEntryMenu)
            } else {
                agenda(state, past, folded, shown, actions, onOpenPast, onEntryMenu, onShopWeek)
            }
        }
        StatusBarEdge(scrolled = listState::scrolledBeneath)
    }
}

/**
 * The whole week side by side, a column a day, as a wall calendar sets it. Past days stay in their place, dimmed;
 * the week's ingredients go to the list from the head.
 */
private fun LazyListScope.weekGrid(state: MealPlanUiState, actions: MealPlanActions, onEntryMenu: (MealPlanEntry, IntRect?) -> Unit) {
    item(key = "week") {
        Row(
            Modifier
                .pageColumn(PageMaxWidth)
                .padding(horizontal = PageMargin),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            if (state.isLoading) {
                repeat(DayOfWeek.entries.size) { DaySkeleton(Modifier.weight(1f)) }
            } else {
                val invited = state.invitedDay
                state.days.forEach { day ->
                    DayColumn(day, state.today, invited = day.date == invited, actions, onEntryMenu, Modifier.weight(1f))
                }
            }
        }
    }
}

/** A day's mark over its meals; a day to come ends with a way to plan one more, or, while empty, a meal's place. */
@Composable
private fun DayColumn(
    day: MealPlanDay,
    today: LocalDate,
    invited: Boolean,
    actions: MealPlanActions,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val past = day.date < today
    val addLabel = stringResource(R.string.plan_add_for, remember(day.date, locale) { weekday(day.date, locale) })
    Column(modifier) {
        DayMark(day.date, day.date == today, past, locale)
        RowsInMotion(day.entries, key = { it.id }, modifier = Modifier.padding(top = Space.s12)) { entry ->
            EntryItem(entry, past, asCard = true, actions, onEntryMenu, Modifier.padding(bottom = GridRowGap))
        }
        if (!past) {
            if (day.entries.isEmpty()) {
                MealPlace(addLabel, invited, onClick = { actions.onAdd(day.date) })
            } else {
                // The circle, not its touch area, stands on the column's edge.
                IconButton(
                    R.drawable.ic_add,
                    addLabel,
                    { actions.onAdd(day.date) },
                    modifier = Modifier.offset(x = -IconButtonReach),
                )
            }
        }
    }
}

/**
 * A card in the week's columns or a row on the agenda: a tap opens the recipe, holding it its actions, which screen
 * readers find on the entry itself.
 */
@Composable
private fun EntryItem(
    entry: MealPlanEntry,
    past: Boolean,
    asCard: Boolean,
    actions: MealPlanActions,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val recipe = entry.recipe
    val title = recipe?.name ?: entry.title
    val meta = listOfNotNull(mealTypeLabel(entry.type), recipe?.let { recipeTime(it) } ?: entry.note.takeIf { it.isNotBlank() })
    val fallbackIcon = if (recipe == null) R.drawable.ic_notes else R.drawable.ic_plate
    val shopLabel = stringResource(R.string.recipe_add_to_list)
    val removeLabel = stringResource(R.string.plan_remove)
    val anchor = rememberMenuAnchor()
    val onClick = { if (recipe != null) actions.onOpenEntry(entry) else onEntryMenu(entry, anchor.bounds()) }
    val onLongClick = { bounds: IntRect? -> onEntryMenu(entry, bounds) }
    val anchored =
        modifier.menuAnchor(anchor).semantics {
            customActions =
                listOfNotNull(
                    recipe?.let {
                        CustomAccessibilityAction(shopLabel) {
                            actions.onShopEntry(entry)
                            true
                        }
                    },
                    CustomAccessibilityAction(removeLabel) {
                        actions.onRemoveEntry(entry)
                        true
                    },
                )
        }
    if (asCard) {
        MealCard(
            title = title,
            image = recipe?.photo,
            meta = meta,
            onClick = onClick,
            onLongClick = onLongClick,
            dimmed = past,
            fallbackIcon = fallbackIcon,
            modifier = anchored,
        )
    } else {
        RecipeRow(
            title = title,
            image = recipe?.photo,
            onClick = onClick,
            onLongClick = onLongClick,
            meta = meta,
            dimmed = past,
            thumbnail = SlotSize,
            fallbackIcon = fallbackIcon,
            modifier = anchored,
        )
    }
}

/** Where a free day's first meal will stand, shaped like its photo; only the [invited] day says what it is for. */
@Composable
private fun MealPlace(label: String, invited: Boolean, onClick: () -> Unit) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier
            .pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { this.contentDescription = label },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(MEAL_PHOTO)
                .clip(AromaTheme.shapes.cardImage)
                .background(AromaTheme.tonalFill)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = null,
                tint = if (invited) colors.accent else colors.inkTertiary,
                modifier = Modifier.size(Glyph.nav),
            )
        }
        if (invited) {
            Text(
                stringResource(R.string.plan_dish),
                style = AromaTheme.type.label,
                color = colors.accent,
                modifier = Modifier.padding(top = CardCaptionTop),
            )
        }
    }
}

@Composable
private fun DaySkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonLine(Modifier.fillMaxWidth(DAY_SHARE))
        Skeleton(
            Modifier
                .padding(top = Space.s16)
                .fillMaxWidth()
                .aspectRatio(MEAL_PHOTO),
            shape = AromaTheme.shapes.cardImage,
        )
        SkeletonLine(
            Modifier
                .padding(top = Space.s12)
                .fillMaxWidth(),
        )
    }
}

private const val DAY_SHARE = 0.4f

/** Fewer past days than this stay unfolded. */
private const val FOLD_FROM = 2

/** Must mirror the page's items: the header, then [agenda]'s folded past and a row per meal or empty day. */
private fun shownIndex(shown: List<MealPlanDay>, day: LocalDate, folded: Boolean): Int? {
    if (shown.none { it.date == day }) return null
    val before = shown.takeWhile { it.date < day }.sumOf { maxOf(1, it.entries.size) }
    return 1 + (if (folded) 1 else 0) + before
}

/**
 * Subtitle like "23.–29. November · KW 48", with a link back when another week is shown. Across a whole week the
 * head also puts the week's ingredients on the list ([onShopWeek]).
 */
@Composable
private fun Header(state: MealPlanUiState, actions: MealPlanActions, modifier: Modifier = Modifier, onShopWeek: (() -> Unit)? = null) {
    val locale = currentLocale()
    val range = remember(state.weekStart, locale) { formatRange(state.weekStart, state.weekEnd, locale) }
    val week = weekNumbers(state.weekStart, state.weekEnd)
    Column(modifier.padding(bottom = HeaderGap)) {
        LargeHeader(
            title = stringResource(R.string.nav_meal_plan),
            subtitle = {
                Column {
                    Subtitle(range + SEPARATOR + week)
                    if (!state.showsToday) TextAction(stringResource(R.string.plan_this_week), actions.onThisWeek)
                }
            },
        ) {
            if (onShopWeek != null) {
                SecondaryButton(stringResource(R.string.plan_week_ingredients), onShopWeek, compact = true, icon = R.drawable.ic_basket)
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
}

/** ISO weeks, as German calendars print them and since a bare "de" locale has no region to count by. */
@Composable
private fun weekNumbers(start: LocalDate, end: LocalDate): String {
    val first = start.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
    val last = end.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
    return if (first == last) {
        stringResource(R.string.plan_week_number, first)
    } else {
        stringResource(R.string.plan_week_numbers, first, last)
    }
}

/** "23.–29. November" in German, "November 23–29" in English; across months "30. Nov.–6. Dez.". */
internal fun formatRange(start: LocalDate, end: LocalDate, locale: Locale): String {
    fun format(date: LocalDate, pattern: String) = date.format(DateTimeFormatter.ofPattern(pattern, locale))
    val german = locale.language == "de"
    return when {
        start.month == end.month && german -> "${format(start, "d.")}–${format(end, "d. MMMM")}"
        start.month == end.month -> "${format(start, "MMMM d")}–${format(end, "d")}"
        german -> "${format(start, "d. MMM")}–${format(end, "d. MMM")}"
        else -> "${format(start, "MMM d")}–${format(end, "MMM d")}"
    }
}

/**
 * The week down the page: the folded [past], a line per meal or free day, then the week's ingredients. Each further
 * meal is its own list item, so adds and removals animate in place. Keys include the date, so a moved meal fades
 * between days instead of sliding across them.
 */
private fun LazyListScope.agenda(
    state: MealPlanUiState,
    past: List<MealPlanDay>,
    folded: Boolean,
    shown: List<MealPlanDay>,
    actions: MealPlanActions,
    onOpenPast: () -> Unit,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    onShopWeek: () -> Unit,
) {
    if (state.isLoading) {
        item(key = "loading") { Loading(Modifier.skeletonRow(this).pageColumn()) }
        return
    }
    if (folded) {
        item(key = "past") {
            PastDays(
                past,
                onOpen = onOpenPast,
                modifier =
                    Modifier
                        .animateOpenRow(this)
                        .pageColumn(),
            )
        }
    }
    val invited = state.invitedDay
    shown.forEachIndexed { index, day ->
        item(key = "day-${day.date}", contentType = "day") {
            DayLine(
                day = day,
                today = state.today,
                invited = day.date == invited,
                actions = actions,
                onEntryMenu = onEntryMenu,
                modifier =
                    Modifier
                        .animateOpenRow(this)
                        .pageColumn()
                        .padding(top = if (index == 0) 0.dp else DayGap),
            )
        }
        day.entries.drop(1).forEach { entry ->
            item(key = "meal-${day.date}-${entry.id}", contentType = "meal") {
                MealLine(
                    entry = entry,
                    past = day.date < state.today,
                    actions = actions,
                    onEntryMenu = onEntryMenu,
                    modifier =
                        Modifier
                            .animateOpenRow(this)
                            .pageColumn()
                            .padding(top = MealGap),
                )
            }
        }
    }
    val recipes = state.weekRecipeIds.size
    if (recipes > 0) {
        item(key = "shop") {
            WeekIngredients(
                recipes = recipes,
                items = state.weekItems,
                onShop = onShopWeek,
                modifier =
                    Modifier
                        .animateRow(this)
                        .pageColumn()
                        .padding(start = PageMargin, end = PageMargin, top = SectionGap),
            )
        }
    }
}

/** The day mark beside the first meal or a plan slot, [invited] in words; past days are dimmed and offer no planning. */
@Composable
private fun DayLine(
    day: MealPlanDay,
    today: LocalDate,
    invited: Boolean,
    actions: MealPlanActions,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = currentLocale()
    val past = day.date < today
    val addLabel = stringResource(R.string.plan_add_for, remember(day.date, locale) { weekday(day.date, locale) })
    Row(modifier.padding(start = PageMargin), verticalAlignment = Alignment.CenterVertically) {
        DayMark(day.date, day.date == today, past, locale, Modifier.width(markWidth()))
        Spacer(Modifier.width(MarkGap))
        // Animated as one unit, so the line keeps its width during the fade.
        AnimatedContent(
            targetState = day.entries.firstOrNull(),
            contentKey = { it?.id },
            transitionSpec = {
                fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier.weight(1f),
            label = "dayFirst",
        ) { first ->
            when {
                first == null && past -> {
                    NothingPlanned(Modifier.padding(end = PageMargin))
                }

                first == null -> {
                    PlanSlot(
                        addLabel,
                        invited = invited,
                        onClick = { actions.onAdd(day.date) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(end = PageMargin),
                    )
                }

                else -> {
                    AgendaEntry(first, past, actions, onEntryMenu) {
                        IconButton(R.drawable.ic_add, addLabel, { actions.onAdd(day.date) })
                    }
                }
            }
        }
    }
}

/** A further meal, indented to the meal column. */
@Composable
private fun MealLine(
    entry: MealPlanEntry,
    past: Boolean,
    actions: MealPlanActions,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.padding(start = PageMargin), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(markWidth() + MarkGap))
        AgendaEntry(entry, past, actions, onEntryMenu, Modifier.weight(1f))
    }
}

/**
 * A meal on the agenda. A day to come keeps the room of its add button beside each of its meals and shows the
 * button, [add], beside the first, so the meals line up.
 */
@Composable
private fun AgendaEntry(
    entry: MealPlanEntry,
    past: Boolean,
    actions: MealPlanActions,
    onEntryMenu: (MealPlanEntry, IntRect?) -> Unit,
    modifier: Modifier = Modifier,
    add: @Composable () -> Unit = {},
) {
    Row(
        modifier.padding(end = if (past) PageMargin else PageMargin - IconButtonReach),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { EntryItem(entry, past, asCard = false, actions, onEntryMenu) }
        if (!past) {
            Box(
                Modifier
                    .padding(start = Space.s8)
                    .size(TouchTarget),
            ) { add() }
        }
    }
}

/** The day mark's column, widened for larger text. */
@Composable
@ReadOnlyComposable
private fun markWidth(): Dp = DayMarkWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)

/** Same size for every day so the column stays aligned; colour alone marks today and past days. */
@Composable
private fun DayMark(
    date: LocalDate,
    isToday: Boolean,
    past: Boolean,
    locale: Locale,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val name = if (isToday) stringResource(R.string.home_today) else remember(date, locale) { weekdayShort(date, locale) }
    val full = remember(date, locale) { weekday(date, locale) }
    val quiet =
        when {
            past -> colors.inkTertiary
            else -> colors.inkSecondary
        }
    Column(modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(
            name,
            style = if (isToday) AromaTheme.type.meta.copy(fontWeight = FontWeight.Medium) else AromaTheme.type.meta,
            color = if (isToday) colors.accent else quiet,
            maxLines = 1,
        )
        Text(
            date.dayOfMonth.toString(),
            style = AromaTheme.type.numeral,
            color = if (isToday) colors.ink else quiet,
            maxLines = 1,
            modifier = Modifier.semantics { this.contentDescription = "$full ${date.dayOfMonth}." },
        )
    }
}

/** Sized like a meal's picture, so an empty day keeps the same row height; only an [invited] slot says what it is for. */
@Composable
private fun PlanSlot(label: String, invited: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = SlotSize)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { this.contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(SlotSize)
                .clip(AromaTheme.shapes.thumbnail)
                .background(AromaTheme.tonalFill)
                .indication(interaction, PressTint),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_add),
                contentDescription = null,
                tint = if (invited) colors.accent else colors.inkTertiary,
                modifier = Modifier.size(Glyph.control),
            )
        }
        if (invited) {
            Spacer(Modifier.width(SlotTextGap))
            Text(stringResource(R.string.plan_dish), style = AromaTheme.type.label, color = colors.accent, maxLines = 2)
        }
    }
}

@Composable
private fun NothingPlanned(modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = SlotSize), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(SlotSize + SlotTextGap))
        Text(stringResource(R.string.plan_nothing_planned), style = AromaTheme.type.bodySmall, color = AromaTheme.colors.inkTertiary)
    }
}

/** The day mark's column and its gap to the meals. */
private val DayMarkWidth = 44.dp
private val MarkGap = Space.s12

/** Shared by meal pictures and plan slots, so every day's first row has the same height. */
private val SlotSize = Space.s64

/** As in recipe rows. */
private val SlotTextGap = Space.s16

private val DayGap = Space.s24
private val MealGap = Space.s12

/** Folded past days, e.g. "Mo–Mi · 2 Gerichte"; a tap unfolds them. */
@Composable
private fun PastDays(days: List<MealPlanDay>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val dishes = days.sumOf { it.entries.size }
    val span = remember(days, locale) { "${weekdayShort(days.first().date, locale)}–${weekdayShort(days.last().date, locale)}" }
    val label = span + SEPARATOR + pluralStringResource(R.plurals.plan_past_dishes, dishes, dishes)
    Row(
        modifier
            .padding(horizontal = PageMargin)
            .padding(bottom = Space.s8)
            .clip(AromaTheme.shapes.round)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.plan_show_past), onClick = onOpen)
            .heightIn(min = TouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = AromaTheme.type.label, color = AromaTheme.colors.inkTertiary, modifier = Modifier.weight(1f))
        Icon(
            painterResource(R.drawable.ic_expand_more),
            contentDescription = null,
            tint = AromaTheme.colors.inkTertiary,
            modifier = Modifier.size(Glyph.control),
        )
    }
}

/** The button sits beside the text where both fit on their lines, else below it. */
@Composable
private fun WeekIngredients(recipes: Int, items: Int?, onShop: () -> Unit, modifier: Modifier = Modifier) {
    val meta =
        listOfNotNull(
            pluralStringResource(R.plurals.plan_week_dishes, recipes, recipes),
            items?.let { pluralStringResource(R.plurals.plan_week_items, it, it) },
        ).joinToString(SEPARATOR)
    // The box's padding above and below is laid out here, measured from the button's pill rather than its touch area.
    TonalBox(modifier, contentPadding = PaddingValues(horizontal = BoxPadding)) {
        Layout(
            contents =
                listOf(
                    {
                        Column {
                            Text(stringResource(R.string.plan_week_ingredients), style = AromaTheme.type.label)
                            Text(meta, style = AromaTheme.type.meta)
                        }
                    },
                    { SecondaryButton(stringResource(R.string.plan_to_list), onShop, compact = true) },
                ),
        ) { (words, action), constraints ->
            val width = constraints.maxWidth
            val edge = BoxPadding.roundToPx()
            val reach = CompactButtonReach.roundToPx()
            val gap = Space.s16.roundToPx()
            val button = action.first().measure(Constraints(maxWidth = width))
            val pill = button.height - reach * 2
            val text = words.first()
            if (text.maxIntrinsicWidth(Constraints.Infinity) + gap + button.width <= width) {
                val placed = text.measure(Constraints(maxWidth = width - gap - button.width))
                val line = maxOf(placed.height, pill)
                layout(width, edge + line + edge) {
                    placed.place(0, edge + (line - placed.height) / 2)
                    button.place(width - button.width, edge + (line - button.height) / 2)
                }
            } else {
                val placed = text.measure(Constraints(maxWidth = width))
                val below = edge + placed.height + Space.s12.roundToPx()
                layout(width, below + pill + edge) {
                    placed.place(0, edge)
                    button.place(0, below - reach)
                }
            }
        }
    }
}

@Composable
private fun Loading(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(DayGap)) {
        repeat(LOADING_DAYS) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(DayMarkWidth), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                    SkeletonLine(Modifier.width(Space.s20))
                    SkeletonLine(Modifier.width(Space.s24))
                }
                Spacer(Modifier.width(MarkGap))
                Skeleton(Modifier.size(SlotSize), shape = AromaTheme.shapes.thumbnail)
                Spacer(Modifier.width(SlotTextGap))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.s8)) {
                    SkeletonLine(Modifier.fillMaxWidth(NAME_SHARE))
                    SkeletonLine(Modifier.fillMaxWidth(META_SHARE))
                }
            }
        }
    }
}

private const val LOADING_DAYS = 4
private const val NAME_SHARE = 0.7f
private const val META_SHARE = 0.4f

private fun MealPlanUiState.entry(id: String?): MealPlanEntry? =
    id?.let { days.firstNotNullOfOrNull { day -> day.entries.firstOrNull { it.id == id } } }
