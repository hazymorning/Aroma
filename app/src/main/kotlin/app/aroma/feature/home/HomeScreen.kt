package app.aroma.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Meal
import app.aroma.core.model.MealPlanEntry
import app.aroma.core.model.MealType
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeSection
import app.aroma.ui.components.BoxHeader
import app.aroma.ui.components.CarouselCardWidth
import app.aroma.ui.components.CarouselPhotoMiddle
import app.aroma.ui.components.CompactButtonReach
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.IconCircleMark
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.MetaLine
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProfileButton
import app.aroma.ui.components.RaiseTabBarOver
import app.aroma.ui.components.RatingStars
import app.aroma.ui.components.RecipeCard
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RecipeMetaLine
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.RoomCloses
import app.aroma.ui.components.RoomOpens
import app.aroma.ui.components.ScrollToTopOnReselect
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SideArrows
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.animateRow
import app.aroma.ui.components.breakable
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.figuresCentred
import app.aroma.ui.components.longestWord
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.mealTypeLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.ratingTouchInset
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.rememberTitleLines
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.spokenList
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BoxGap
import app.aroma.ui.theme.BoxPadding
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.tabular
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Time of day for the greeting; [asks] is the meal a greeting may ask about unless today's plan has it. */
enum class Greeting(val asks: MealType?) {
    Morning(MealType.Breakfast),
    Midday(MealType.Lunch),
    Afternoon(MealType.Dinner),
    Evening(MealType.Dinner),
    Night(null),
}

/** A recently cooked recipe awaiting a rating; [stars] is set once tapped. */
data class RateReminder(
    val recipeId: String,
    val name: String,
    val photo: Photo?,
    val stars: Int? = null,
)

/**
 * [week] is today's Monday-to-Sunday plan, and [quick] recipes are ready in half an hour.
 * [suggestions] match [meal], or are any recipes when no organizer names it, and stay the same all day.
 */
data class HomeUiState(
    val greeting: Greeting = Greeting.Afternoon,
    /** Greeted by name; its initial marks the settings button. */
    val name: String? = null,
    val date: LocalDate = LocalDate.now(),
    val week: List<MealPlanEntry> = emptyList(),
    val meal: Meal = Meal.Dinner,
    val suggestions: List<RecipeSummary> = emptyList(),
    val suggestionsForMeal: Boolean = false,
    val quick: List<RecipeSummary> = emptyList(),
    val recent: List<RecipeSummary> = emptyList(),
    /** Unchecked items on the current shopping list. */
    val openItems: Int = 0,
    /** Ingredients marked at hand today, for the what-can-I-cook box. */
    val pantry: List<String> = emptyList(),
    /** As chosen in the settings. */
    val sections: Set<HomeSection> = HomeSection.SHOWN_BY_DEFAULT,
    val toRate: RateReminder? = null,
    /** False shows the empty state that invites the first recipe. */
    val hasRecipes: Boolean = true,
    val isLoading: Boolean = true,
) {
    val weekStart: LocalDate get() = date.with(DayOfWeek.MONDAY)

    /** Today's meals in day order. */
    val todays: List<MealPlanEntry> get() = week.filter { it.date == date }.sortedBy { it.type.hour }

    /** The greeting may ask about a meal only once the plan has loaded and lacks it, and there are recipes to answer with. */
    val mayAsk: Boolean
        get() {
            val meal = greeting.asks ?: return false
            return hasRecipes && (!isLoading || week.isNotEmpty()) && todays.none { it.type == meal }
        }
}

/**
 * Picks by date, so the greeting changes daily but stays the same within a day.
 * A question the plan already answers falls back to a plain greeting.
 */
internal fun greetingOf(plain: List<String>, asking: List<String>, date: LocalDate, mayAsk: Boolean): String {
    val day = date.toEpochDay()
    val pick = Math.floorMod(day, (plain.size + asking.size).toLong()).toInt()
    return when {
        pick < plain.size -> plain[pick]
        mayAsk -> asking[pick - plain.size]
        else -> plain[Math.floorMod(day, plain.size.toLong()).toInt()]
    }
}

/** Puts [name] before the closing punctuation: "Was gibt's heute Abend, Lena?". */
internal fun addressed(greeting: String, name: String?): String {
    val who = name?.trim()?.takeIf { it.isNotEmpty() } ?: return greeting
    val end = greeting.takeLastWhile { it in CLOSING }
    return greeting.dropLast(end.length) + ", " + who + end
}

/** Closing punctuation that moves after the name. */
private const val CLOSING = "?!.…"

data class HomeActions(
    val onSearch: () -> Unit = {},
    val onOpenRecipe: (String) -> Unit = {},
    val onCook: (String) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onOpenSettings: () -> Unit = {},
    /** Opens all recipes for a meal under the given title. */
    val onShowMeal: (Meal, String) -> Unit = { _, _ -> },
    val onShowAllRecipes: () -> Unit = {},
    /** Opens the plan at a day, or at today when null. */
    val onOpenPlan: (LocalDate?) -> Unit = {},
    val onPlanToday: (RecipeSummary) -> Unit = {},
    val onOpenShopping: () -> Unit = {},
    /** Opens what-can-I-cook for the ingredients at hand. */
    val onOpenPantry: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
    /** Before the first recipe: the ways to bring recipes back, and what the signature promises. */
    val onRestoreBackup: () -> Unit = {},
    val onConnectMealie: () -> Unit = {},
    val onRateCooked: (Int) -> Unit = {},
    val onDismissReminder: () -> Unit = {},
)

/** Order within the day, used to find today's next meal. */
private val MealType.hour: Int
    get() =
        when (this) {
            MealType.Breakfast -> 0
            MealType.Lunch -> 1
            MealType.Snack -> 2
            MealType.Dinner, MealType.Side -> 3
            MealType.Dessert, MealType.Drink -> 4
        }

/** Sections follow the settings, and no recipe appears twice on the page. */
@Composable
fun HomeScreen(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    ScrollToTopOnReselect(listState)
    RaiseTabBarOver(listState)
    val inspiration = remember(state.week, state.date, state.suggestions, state.quick, state.recent, state.sections) { state.inspiration() }
    val shown = HomeBoxes(state, inspiration)
    // On a short window today's photo leaves room for its name and buttons.
    val photoMax = LocalWindowInfo.current.containerDpSize.height * TODAY_PHOTO_MAX_SHARE
    val twoColumns = LocalWindowLayout.current.twoPanes && (state.isLoading || (shown.left && shown.right))
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Two columns from 840 dp, as long as each has something to hold.
        val columns = if (twoColumns) Panes.even(maxWidth) else null
        val columnWidth = columns?.total ?: ReadingWidth
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") { HomeHeader(state, actions, Modifier.pageColumn(columnWidth)) }
            when {
                state.isLoading -> {
                    item(key = "loading") { HomeLoading(columns, photoMax, Modifier.skeletonRow(this).pageColumn(columnWidth)) }
                }

                columns != null -> {
                    item(key = "columns") {
                        Row(Modifier.width(columns.total)) {
                            // Today's dish and the newest recipe, the photos, on the left; the week and what keeps it going on the right.
                            LeftColumn(state, shown, inspiration, actions, photoMax, Modifier.width(columns.start))
                            RightColumn(state, shown, inspiration, actions, Modifier.width(columns.end))
                        }
                    }
                    ideas(state, inspiration, actions, columnWidth)
                }

                else -> {
                    if (shown.today) {
                        item(key = "today") {
                            TodayBox(
                                state = state,
                                suggestions = inspiration.forToday,
                                actions = actions,
                                photoMax = photoMax,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .pageColumn()
                                        .boxAfter(false),
                            )
                        }
                    }
                    if (shown.firstUse) {
                        item(key = "first") {
                            FirstRecipe(
                                actions = actions,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .pageColumn()
                                        .boxAfter(shown.today),
                            )
                        }
                    }
                    if (shown.week) {
                        item(key = "week") {
                            WeekBox(
                                state = state,
                                onOpenPlan = actions.onOpenPlan,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .pageColumn()
                                        .boxAfter(shown.today || shown.firstUse),
                            )
                        }
                    }
                    if (shown.shopping) {
                        item(key = "shopping") {
                            ShoppingBox(
                                open = state.openItems,
                                onOpen = actions.onOpenShopping,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .pageColumn()
                                        .boxAfter(shown.today || shown.firstUse || shown.week),
                            )
                        }
                    }
                    if (shown.pantry) {
                        item(key = "pantry") {
                            PantryBox(
                                have = state.pantry,
                                onOpen = actions.onOpenPantry,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .pageColumn()
                                        .boxAfter(shown.today || shown.firstUse || shown.week || shown.shopping),
                            )
                        }
                    }
                    item(key = "rate") {
                        RatePromptSlot(
                            state.toRate,
                            actions,
                            Modifier
                                .animateRow(this)
                                .pageColumn(),
                        )
                    }
                    ideas(state, inspiration, actions, columnWidth)
                    if (inspiration.quick.isNotEmpty()) {
                        item(key = "quick") {
                            Quick(
                                inspiration.quick,
                                actions,
                                Modifier
                                    .animateRow(this)
                                    .pageColumn(),
                            )
                        }
                    }
                    inspiration.newest?.let { newest ->
                        item(key = "newest") {
                            Newest(
                                newest,
                                actions,
                                Modifier
                                    .animateRow(this)
                                    .pageColumn(),
                            )
                        }
                    }
                }
            }
        }
        StatusBarEdge(scrolled = listState::scrolledBeneath)
    }
}

/** Which boxes Home shows, as the settings choose and as far as there is something to show. */
private class HomeBoxes(state: HomeUiState, inspiration: Inspiration) {
    val firstUse = !state.hasRecipes

    // Before the first recipe, today shows only what is planned, and the first box takes its place.
    val today = HomeSection.Today in state.sections && (!firstUse || state.todays.isNotEmpty())
    val week = HomeSection.Week in state.sections
    val shopping = HomeSection.Shopping in state.sections && state.openItems > 0

    // Only useful once there are a few recipes to match.
    val pantry = HomeSection.Pantry in state.sections && state.recent.size >= SECTION_LEAST

    /** What the left of two columns holds: today and the newest recipe. */
    val left = today || firstUse || inspiration.newest != null

    /** What the right holds: the week, the list, the pantry, the rating and quick recipes. */
    val right = week || shopping || pantry || state.toRate != null || inspiration.quick.isNotEmpty()
}

@Composable
private fun LeftColumn(
    state: HomeUiState,
    shown: HomeBoxes,
    inspiration: Inspiration,
    actions: HomeActions,
    photoMax: Dp,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        AnimatedVisibility(shown.today, enter = RoomOpens, exit = RoomCloses) {
            TodayBox(state, inspiration.forToday, actions, photoMax, Modifier.boxAfter(false))
        }
        AnimatedVisibility(shown.firstUse, enter = RoomOpens, exit = RoomCloses) {
            FirstRecipe(actions, Modifier.boxAfter(shown.today))
        }
        inspiration.newest?.let { newest ->
            Newest(newest, actions, top = if (shown.today || shown.firstUse) SectionGap else 0.dp)
        }
    }
}

@Composable
private fun RightColumn(
    state: HomeUiState,
    shown: HomeBoxes,
    inspiration: Inspiration,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        AnimatedVisibility(shown.week, enter = RoomOpens, exit = RoomCloses) {
            WeekBox(state, actions.onOpenPlan, Modifier.boxAfter(false))
        }
        AnimatedVisibility(shown.shopping, enter = RoomOpens, exit = RoomCloses) {
            ShoppingBox(state.openItems, actions.onOpenShopping, Modifier.boxAfter(shown.week))
        }
        AnimatedVisibility(shown.pantry, enter = RoomOpens, exit = RoomCloses) {
            PantryBox(state.pantry, actions.onOpenPantry, Modifier.boxAfter(shown.week || shown.shopping))
        }
        RatePromptSlot(state.toRate, actions, gap = if (shown.week || shown.shopping || shown.pantry) BoxGap else 0.dp)
        if (inspiration.quick.isNotEmpty()) {
            val above = shown.week || shown.shopping || shown.pantry || state.toRate != null
            Quick(inspiration.quick, actions, top = if (above) SectionGap else 0.dp)
        }
    }
}

/** The day's ideas, their row running on to the page's edges, its first card on the margin of the [columnWidth]. */
private fun LazyListScope.ideas(state: HomeUiState, inspiration: Inspiration, actions: HomeActions, columnWidth: Dp) {
    if (inspiration.ideas.isEmpty()) return
    item(key = "ideas") {
        val mealName = mealLabel(state.meal)
        Ideas(
            recipes = inspiration.ideas,
            actions = actions,
            onShowAll =
                if (state.suggestionsForMeal) {
                    { actions.onShowMeal(state.meal, mealName) }
                } else {
                    actions.onShowAllRecipes
                },
            columnWidth = columnWidth,
            modifier =
                Modifier
                    .animateRow(this)
                    .fillMaxWidth(),
        )
    }
}

/** A box on the page margin, [BoxGap] under the box before it; the first relies on the header's own spacing. */
private fun Modifier.boxAfter(another: Boolean): Modifier =
    padding(start = PageMargin, end = PageMargin, top = if (another) BoxGap else 0.dp)

/** Recipes per section, with no recipe in more than one. */
internal data class Inspiration(
    val forToday: List<RecipeSummary>,
    val ideas: List<RecipeSummary>,
    val quick: List<RecipeSummary>,
    val newest: RecipeSummary?,
)

/**
 * Fills sections top-down without repeats, starting after today's planned meals.
 * Ideas and quick are dropped when they cannot show [SECTION_LEAST] recipes.
 */
internal fun HomeUiState.inspiration(): Inspiration {
    val seen = if (HomeSection.Today in sections) todays.mapNotNull { it.recipe?.id }.toMutableSet() else mutableSetOf()

    fun pick(from: List<RecipeSummary>, most: Int, least: Int): List<RecipeSummary> {
        val picked = from.filter { it.id !in seen }.distinctBy { it.id }.take(most)
        if (picked.size < least) return emptyList()
        seen += picked.map { it.id }
        return picked
    }
    // Hidden sections pick nothing, leaving their recipes to the rest.
    val forToday = if (HomeSection.Today in sections && todays.isEmpty()) pick(suggestions, TODAY_SUGGESTIONS, 1) else emptyList()
    val ideas = if (HomeSection.Ideas in sections) pick(suggestions, IDEAS, SECTION_LEAST) else emptyList()
    val quick = if (HomeSection.Quick in sections) pick(quick, QUICK_ROWS, SECTION_LEAST) else emptyList()
    val newest = if (HomeSection.Newest in sections) pick(recent, 1, 1).firstOrNull() else null
    return Inspiration(forToday, ideas, quick, newest)
}

private const val TODAY_SUGGESTIONS = 3
private const val IDEAS = 8
private const val QUICK_ROWS = 3
private const val SECTION_LEAST = 3

/** Greeting and date beside search and settings; [greetingOf] picks the greeting. */
@Composable
private fun HomeHeader(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val (plain, asking) =
        when (state.greeting) {
            Greeting.Morning -> R.array.greeting_morning to R.array.greeting_morning_ask
            Greeting.Midday -> R.array.greeting_midday to R.array.greeting_midday_ask
            Greeting.Afternoon -> R.array.greeting_afternoon to R.array.greeting_afternoon_ask
            Greeting.Evening -> R.array.greeting_evening to R.array.greeting_evening_ask
            Greeting.Night -> R.array.greeting_night to null
        }
    // Before the first recipe Home welcomes; its usual greetings would ask about meals it cannot help with yet.
    val greeting =
        addressed(
            if (!state.isLoading && !state.hasRecipes) {
                stringResource(R.string.home_welcome)
            } else {
                greetingOf(
                    plain = stringArrayResource(plain).toList(),
                    asking = asking?.let { stringArrayResource(it).toList() }.orEmpty(),
                    date = state.date,
                    mayAsk = state.mayAsk,
                )
            },
            state.name,
        )
    val locale = currentLocale()
    val date = remember(state.date, locale) { longDate(state.date, locale) }
    val buttons: @Composable () -> Unit = {
        // Search comes with the first recipe to find.
        if (state.hasRecipes) {
            IconButton(R.drawable.ic_search, stringResource(R.string.search_recipes_hint), actions.onSearch, place = IconButtonPlace.Header)
        }
        ProfileButton(state.name, stringResource(R.string.settings_title), actions.onOpenSettings)
    }
    Column(modifier.padding(bottom = HeaderGap)) {
        // The greeting stays beside the buttons, as large as it can be in as few lines as it can take there.
        BoxWithConstraints {
            val measurer = rememberTextMeasurer()
            val display = AromaTheme.type.display
            val beside = maxWidth - PageMargin - (PageMargin - IconButtonReach) - Space.s8 - TouchTarget * 2
            val style =
                with(LocalDensity.current) {
                    remember(greeting, display, beside) { greetingStyle(measurer, greeting, display, beside.roundToPx()) }
                }
            LargeHeader(title = greeting, titleStyle = style, subtitle = { Subtitle(date) }) { buttons() }
        }
    }
}

/**
 * Of the [greetingSizes], the largest at which [greeting] takes the fewest lines in [width] with every word whole,
 * as titles are set without hyphens; the smallest if a word is too wide even there.
 */
private fun greetingStyle(measurer: TextMeasurer, greeting: String, display: TextStyle, width: Int): TextStyle {
    val sizes = greetingSizes(display)
    val whole = sizes.map { it.copy(hyphens = Hyphens.None) }.filter { measurer.longestWord(greeting, it) <= width }
    if (whole.isEmpty()) return sizes.last()
    val lines = whole.map { it to measurer.measure(greeting.breakable(), it, constraints = Constraints(maxWidth = width)).lineCount }
    val fewest = lines.minOf { it.second }
    return lines.first { it.second == fewest }.first
}

/** The page title's style and a few steps smaller, down to four fifths of its size. */
private fun greetingSizes(display: TextStyle): List<TextStyle> =
    (0..GREETING_STEPS).map { step ->
        val scale = 1f - step * GREETING_STEP
        display.copy(fontSize = display.fontSize * scale, lineHeight = display.lineHeight * scale)
    }

private const val GREETING_STEPS = 4
private const val GREETING_STEP = 0.05f

/** "Dienstag, 24. November" in German, "Tuesday, November 24" in English. */
private fun longDate(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern(if (locale.language == "de") "EEEE, d. MMMM" else "EEEE, MMMM d", locale))

/** Today's next planned meal and the rest of the day, or suggestions when nothing is planned. */
@Composable
private fun TodayBox(
    state: HomeUiState,
    suggestions: List<RecipeSummary>,
    actions: HomeActions,
    photoMax: Dp,
    modifier: Modifier = Modifier,
) {
    val todays = state.todays
    val next = todays.firstOrNull { it.type.hour >= state.meal.mealType.hour } ?: todays.lastOrNull()
    AnimatedContent(
        // Pass the whole state so the outgoing box keeps its content.
        targetState = Today(next, if (next == null) emptyList() else todays - next, suggestions),
        contentKey = { it.next?.id },
        transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier,
        label = "today",
    ) { today ->
        val meal = today.next
        if (meal == null) NothingPlanned(today.suggestions, actions) else PlannedToday(meal, today.others, actions, photoMax)
    }
}

private data class Today(val next: MealPlanEntry?, val others: List<MealPlanEntry>, val suggestions: List<RecipeSummary>)

@Composable
private fun PlannedToday(
    next: MealPlanEntry,
    others: List<MealPlanEntry>,
    actions: HomeActions,
    photoMax: Dp,
    modifier: Modifier = Modifier,
) {
    val recipe = next.recipe
    TonalBox(modifier, contentPadding = PaddingValues()) {
        if (recipe != null) {
            RecipeImage(
                image = recipe.photo,
                size = PhotoSize.Small,
                modifier =
                    Modifier
                        .photoSize(TODAY_PHOTO, photoMax)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.home_open_recipe),
                        ) { actions.onOpenRecipe(recipe.id) }
                        // The photo is a button: TalkBack names it by its recipe.
                        .semantics { contentDescription = recipe.name },
            )
        }
        // The buttons stand as far from the box's foot as from its side, measured from their pills.
        val foot = if (recipe != null) BoxPadding - CompactButtonReach else BoxPadding
        Column(Modifier.padding(start = BoxPadding, end = BoxPadding, top = BoxPadding, bottom = foot)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = todayMealLabel(next.type),
                    style = AromaTheme.type.label,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                if (recipe != null) recipeTime(recipe)?.let { MetaLine(listOf(it), icon = R.drawable.ic_clock) }
            }
            Text(
                text = recipe?.name ?: next.title,
                style = AromaTheme.type.section,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier =
                    Modifier
                        .padding(top = EyebrowGap)
                        .semantics { heading() },
            )
            if (recipe == null && next.note.isNotBlank()) {
                Text(next.note, style = AromaTheme.type.bodySmall, modifier = Modifier.padding(top = Space.s4))
            }
            if (recipe != null) {
                // With large text the second button moves under the first instead of being cut short.
                FlowRow(
                    Modifier.padding(top = Space.s16 - CompactButtonReach),
                    horizontalArrangement = Arrangement.spacedBy(Space.s8),
                    verticalArrangement = Arrangement.spacedBy(Space.s8),
                ) {
                    PrimaryButton(
                        stringResource(R.string.recipe_start_cooking),
                        { actions.onCook(recipe.id) },
                        compact = true,
                        icon = R.drawable.ic_cooking,
                    )
                    SecondaryButton(stringResource(R.string.home_recipe), { actions.onOpenRecipe(recipe.id) }, compact = true)
                }
            }
        }
        if (others.isNotEmpty()) {
            Column(
                Modifier.padding(start = BoxPadding, end = BoxPadding, bottom = BoxPadding),
                verticalArrangement = Arrangement.spacedBy(Space.s12),
            ) {
                others.forEach { entry -> PlannedRow(entry, actions) }
            }
        }
    }
}

@Composable
private fun PlannedRow(entry: MealPlanEntry, actions: HomeActions) {
    val recipe = entry.recipe
    RecipeRow(
        title = recipe?.name ?: entry.title,
        image = recipe?.photo,
        onClick = { if (recipe != null) actions.onOpenRecipe(recipe.id) else actions.onOpenPlan(entry.date) },
        meta = listOfNotNull(mealTypeLabel(entry.type), recipe?.let { recipeTime(it) }),
        fallbackIcon = if (recipe == null) R.drawable.ic_notes else R.drawable.ic_plate,
    )
}

/**
 * Before the first recipe, in the Today box's place: where recipes come from, the page's one ink button, and for
 * someone who has recipes already, the ways to bring them back.
 */
@Composable
private fun FirstRecipe(actions: HomeActions, modifier: Modifier = Modifier) {
    TonalBox(modifier) {
        Text(stringResource(R.string.first_recipe_title), style = AromaTheme.type.section, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.home_first_sources),
            style = AromaTheme.type.bodySmall,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(top = Space.s4),
        )
        PrimaryButton(
            stringResource(R.string.recipes_add),
            actions.onAddRecipe,
            compact = true,
            icon = R.drawable.ic_add,
            modifier = Modifier.padding(top = Space.s16 - CompactButtonReach),
        )
        Text(
            stringResource(R.string.home_first_returning),
            style = AromaTheme.type.meta,
            modifier = Modifier.padding(top = Space.s24 - CompactButtonReach),
        )
        // With large text the second way moves under the first instead of being cut short.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
            TextAction(stringResource(R.string.home_first_restore), actions.onRestoreBackup)
            TextAction(stringResource(R.string.home_first_mealie), actions.onConnectMealie)
        }
    }
}

/** Today-relative meal label, e.g. "Heute Abend". */
@Composable
private fun todayMealLabel(type: MealType): String =
    when (type) {
        MealType.Breakfast -> stringResource(R.string.home_today_breakfast)
        MealType.Lunch -> stringResource(R.string.home_today_lunch)
        MealType.Dinner -> stringResource(R.string.home_today_dinner)
        else -> stringResource(R.string.home_today_other, mealTypeLabel(type))
    }

@Composable
private fun NothingPlanned(suggestions: List<RecipeSummary>, actions: HomeActions, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    TonalBox(modifier) {
        BoxHeader(stringResource(R.string.home_today_empty))
        if (suggestions.isEmpty()) {
            TextAction(stringResource(R.string.home_today_plan), { actions.onOpenPlan(null) }, icon = R.drawable.ic_add)
        } else {
            Column(Modifier.padding(top = Space.s12), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
                suggestions.forEach { recipe ->
                    RecipeRow(
                        recipe = recipe,
                        onClick = { actions.onOpenRecipe(recipe.id) },
                        onLongClick = { actions.onRecipeMenu(recipe, it) },
                        trailing = {
                            TextAction(stringResource(R.string.recipe_action_plan), {
                                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                actions.onPlanToday(recipe)
                            })
                        },
                    )
                }
            }
        }
    }
}

/** Tapping a day opens the plan there; tapping the header opens it at today. */
@Composable
private fun WeekBox(state: HomeUiState, onOpenPlan: (LocalDate?) -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val planned = remember(state.week) { state.week.map { it.date }.toSet() }
    val days = remember(state.weekStart) { (0L until DAYS).map { state.weekStart.plusDays(it) } }
    // A week with nothing planned has no row of marks, so no empty row stands under its dates.
    val marked = days.any { it in planned }
    TonalBox(modifier, contentPadding = PaddingValues(start = BoxPadding, end = BoxPadding, bottom = Space.s12)) {
        BoxHeader(
            title = stringResource(R.string.home_this_week),
            // No count of nothing: an empty week shows as much in its strip.
            meta =
                days.count { it in planned }.takeIf { it > 0 }?.let { count ->
                    pluralStringResource(R.plurals.home_week_planned, count, count, DAYS)
                },
            chevron = true,
            modifier =
                Modifier
                    .heightIn(min = TouchTarget)
                    .clickable(role = Role.Button) { onOpenPlan(null) },
        )
        Row(
            Modifier
                .padding(top = Space.s4)
                .balancedBelow(),
        ) {
            days.forEach { day ->
                WeekDay(
                    day = day,
                    today = state.date,
                    planned = day in planned,
                    marked = marked,
                    locale = locale,
                    onClick = { onOpenPlan(day) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private const val DAYS = 7L

/**
 * Centred in their columns, the days stand in from the box's sides by more than its padding. The strip leaves as
 * much again below itself, so it sits as far from the box's foot as from its sides.
 */
private fun Modifier.balancedBelow(): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        // Rounded as the circle's place in its column is, so the two match to the pixel.
        val inset = ((placeable.width / DAYS.toFloat() - TodayCircle.toPx()) / 2).roundToInt().coerceAtLeast(0)
        layout(placeable.width, placeable.height + inset) { placeable.place(0, 0) }
    }

@Composable
private fun WeekDay(
    day: LocalDate,
    today: LocalDate,
    planned: Boolean,
    marked: Boolean,
    locale: Locale,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AromaTheme.colors
    val past = day.isBefore(today)
    val isToday = day == today
    val name = remember(day, locale) { weekdayShort(day, locale) }
    val described = stringResource(if (planned) R.string.home_week_day_planned else R.string.home_week_day_free, name, day.dayOfMonth)
    Column(
        modifier
            .clip(AromaTheme.shapes.box)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Space.s4)
            .semantics(mergeDescendants = true) {
                contentDescription = described
                selected = isToday
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, style = AromaTheme.type.meta, color = if (past) colors.inkTertiary else colors.inkSecondary)
        Box(
            Modifier
                .padding(top = Space.s4)
                .size(TodayCircle)
                .then(if (isToday) Modifier.background(colors.ink, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val figureStyle = AromaTheme.type.cardTitle.tabular()
            Text(
                text = day.dayOfMonth.toString(),
                style = figureStyle,
                color =
                    when {
                        isToday -> colors.onInk
                        past -> colors.inkTertiary
                        else -> colors.ink
                    },
                textAlign = TextAlign.Center,
                modifier = Modifier.figuresCentred(figureStyle.fontSize),
            )
        }
        if (marked) {
            Box(
                Modifier
                    .padding(top = Space.s4)
                    .size(PlannedDot)
                    .then(if (planned) Modifier.background(colors.accent, CircleShape) else Modifier),
            )
        }
    }
}

private val TodayCircle = 32.dp
private val PlannedDot = 4.dp

@Composable
private fun ShoppingBox(open: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    TonalBox(modifier, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircleMark(R.drawable.ic_basket)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = Space.s12),
            ) {
                Text(stringResource(R.string.home_shopping_list), style = AromaTheme.type.label)
                RollingText(pluralStringResource(R.plurals.home_shopping_open, open, open), style = AromaTheme.type.meta)
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = AromaTheme.colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

/** Lists today's ingredients at hand, e.g. "Mit Zucchini, Feta und Reis", or a hint when there are none. */
@Composable
private fun PantryBox(have: List<String>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    TonalBox(modifier, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircleMark(R.drawable.ic_pantry)
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = Space.s12),
            ) {
                Text(stringResource(R.string.pantry_title), style = AromaTheme.type.label)
                Text(
                    text =
                        if (have.isEmpty()) {
                            stringResource(
                                R.string.pantry_hint,
                            )
                        } else {
                            stringResource(R.string.pantry_with, spokenList(have))
                        },
                    style = AromaTheme.type.meta,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = AromaTheme.colors.inkSecondary,
                modifier = Modifier.size(Glyph.control),
            )
        }
    }
}

/** The title keeps to the page's column, [columnWidth] wide, while the row runs on past it to the page's edges. */
@Composable
private fun Ideas(
    recipes: List<RecipeSummary>,
    actions: HomeActions,
    onShowAll: () -> Unit,
    columnWidth: Dp,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.padding(top = SectionGap)) {
        // The first card stands on the column's margin.
        val inset = ((maxWidth - columnWidth) / 2).coerceAtLeast(0.dp) + PageMargin
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            SectionTitle(
                title = stringResource(R.string.home_ideas),
                actionLabel = stringResource(R.string.action_show_all),
                onAction = onShowAll,
                modifier =
                    Modifier
                        .pageColumn(columnWidth)
                        .padding(bottom = SectionTitleGap),
            )
            IdeasRow(recipes, actions, inset)
        }
    }
}

@Composable
private fun IdeasRow(recipes: List<RecipeSummary>, actions: HomeActions, inset: Dp) {
    val lines = rememberTitleLines(recipes.map { it.name }, CarouselCardWidth)
    val row = rememberLazyListState()
    SideArrows(row, CarouselPhotoMiddle) {
        LazyRow(
            state = row,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = inset),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            items(recipes, key = { it.id }) { recipe ->
                RecipeCard(
                    recipe = recipe,
                    onClick = { actions.onOpenRecipe(recipe.id) },
                    onLongClick = { actions.onRecipeMenu(recipe, it) },
                    titleLines = lines,
                    modifier = Modifier.width(CarouselCardWidth),
                )
            }
        }
    }
}

/** [top] is the room above the section, none where it leads a column. */
@Composable
private fun Quick(recipes: List<RecipeSummary>, actions: HomeActions, modifier: Modifier = Modifier, top: Dp = SectionGap) {
    Column(modifier.padding(top = top)) {
        SectionTitle(stringResource(R.string.home_quick), Modifier.padding(bottom = SectionTitleGap))
        Column(Modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
            recipes.forEach { recipe ->
                RecipeRow(
                    recipe = recipe,
                    onClick = { actions.onOpenRecipe(recipe.id) },
                    onLongClick = { actions.onRecipeMenu(recipe, it) },
                )
            }
        }
    }
}

/** [top] is the room above the section, none where it leads a column. */
@Composable
private fun Newest(recipe: RecipeSummary, actions: HomeActions, modifier: Modifier = Modifier, top: Dp = SectionGap) {
    Column(modifier.padding(top = top)) {
        SectionTitle(stringResource(R.string.home_newest), Modifier.padding(bottom = SectionTitleGap))
        Column(
            Modifier
                .padding(horizontal = PageMargin)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(R.string.home_open_recipe),
                ) { actions.onOpenRecipe(recipe.id) },
        ) {
            RecipeImage(
                image = recipe.photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(NEWEST_PHOTO),
            )
            Text(
                recipe.name,
                style = AromaTheme.type.section,
                modifier = Modifier.padding(top = Space.s12),
            )
            if (recipe.description.isNotBlank()) {
                Text(
                    text = recipe.description,
                    style = AromaTheme.type.headnote,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = Space.s4),
                )
            }
            RecipeMetaLine(recipe, Modifier.padding(top = Space.s8))
        }
    }
}

private const val TODAY_PHOTO = 16f / 10f

/** Today's photo takes at most this share of the window's height. */
private const val TODAY_PHOTO_MAX_SHARE = 0.45f
private const val NEWEST_PHOTO = 4f / 3f

/**
 * Cross-fades the rate prompt without animating its size; [roomAtOnce] times the size change. The prompt stands
 * [gap] under the box before it.
 */
@Composable
private fun RatePromptSlot(toRate: RateReminder?, actions: HomeActions, modifier: Modifier = Modifier, gap: Dp = BoxGap) {
    AnimatedContent(
        targetState = toRate,
        contentKey = { it?.recipeId },
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier.fillMaxWidth(),
        label = "ratePrompt",
    ) { reminder ->
        if (reminder != null) RatePrompt(reminder, actions, gap)
    }
}

/**
 * Snaps to the new size: at once when growing, and halfway into the fade-out when shrinking,
 * so the list closes up only over a box that has nearly faded.
 */
private fun roomAtOnce(): SizeTransform =
    SizeTransform(clip = false) { initial, target -> if (target.height < initial.height) snap(Motion.EDGE / 2) else snap() }

/** In-app rating prompt for the last cooked recipe, instead of a notification. */
@Composable
private fun RatePrompt(toRate: RateReminder, actions: HomeActions, gap: Dp) {
    TonalBox(Modifier.padding(start = PageMargin, end = PageMargin, top = gap), contentPadding = PaddingValues()) {
        Box {
            // Bottom gap matches the top once the stars' touch padding is subtracted.
            Row(Modifier.padding(start = BoxPadding, top = Space.s12, bottom = Space.s16 - ratingTouchInset(RateStarSize))) {
                RecipeImage(
                    image = toRate.photo,
                    size = PhotoSize.Small,
                    shape = AromaTheme.shapes.thumbnail,
                    fallbackIconSize = Glyph.control,
                    modifier =
                        Modifier
                            .padding(top = Space.s4)
                            .size(app.aroma.ui.theme.ThumbnailSize)
                            .clip(AromaTheme.shapes.thumbnail)
                            .clickable(onClickLabel = stringResource(R.string.home_open_recipe)) { actions.onOpenRecipe(toRate.recipeId) }
                            .semantics { contentDescription = toRate.name },
                )
                Spacer(Modifier.width(Space.s16))
                // Text clears the close button, but the stars may pass under it so five fit on small phones.
                Column(Modifier.weight(1f)) {
                    // Same eyebrow style as today's box.
                    Text(
                        text = stringResource(R.string.cook_rate_question),
                        style = AromaTheme.type.label,
                        color = AromaTheme.colors.inkSecondary,
                        modifier = Modifier.padding(end = TouchTarget, bottom = EyebrowGap),
                    )
                    Text(
                        text = toRate.name,
                        style = AromaTheme.type.cardTitle,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = TouchTarget),
                    )
                    RatingStars(
                        rating = toRate.stars?.toDouble(),
                        starSize = RateStarSize,
                        onRate = actions.onRateCooked,
                        // Aligns the first star's glyph, not its touch area, with the text.
                        modifier = Modifier.offset(x = -ratingTouchInset(RateStarSize)),
                    )
                }
            }
            IconButton(
                R.drawable.ic_close,
                stringResource(R.string.home_rate_dismiss),
                actions.onDismissReminder,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = Space.s4, end = Space.s4),
            )
        }
    }
}

private val RateStarSize = 28.dp

/** Today's box and the week, in one column or side by side as the page will set them. */
@Composable
private fun HomeLoading(columns: Panes?, photoMax: Dp, modifier: Modifier = Modifier) {
    if (columns == null) {
        Column(modifier.padding(horizontal = PageMargin)) {
            TodaySkeleton(photoMax)
            WeekSkeleton(Modifier.padding(top = BoxGap))
        }
    } else {
        Row(modifier) {
            TodaySkeleton(
                photoMax,
                Modifier
                    .width(columns.start)
                    .padding(horizontal = PageMargin),
            )
            WeekSkeleton(
                Modifier
                    .width(columns.end)
                    .padding(horizontal = PageMargin),
            )
        }
    }
}

@Composable
private fun TodaySkeleton(photoMax: Dp, modifier: Modifier = Modifier) {
    Column(modifier) {
        Skeleton(Modifier.photoSize(TODAY_PHOTO, photoMax), shape = AromaTheme.shapes.box)
        SkeletonLine(
            Modifier
                .padding(top = Space.s16)
                .fillMaxWidth(TITLE_SHARE),
        )
    }
}

@Composable
private fun WeekSkeleton(modifier: Modifier = Modifier) {
    Skeleton(
        modifier
            .fillMaxWidth()
            .height(WeekSkeletonHeight),
        shape = AromaTheme.shapes.box,
    )
}

private const val TITLE_SHARE = 0.6f
private val WeekSkeletonHeight = 120.dp
