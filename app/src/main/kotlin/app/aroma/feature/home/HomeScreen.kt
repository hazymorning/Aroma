package app.aroma.feature.home

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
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
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.IconCircleMark
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.MetaLine
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProfileButton
import app.aroma.ui.components.RatingStars
import app.aroma.ui.components.RecipeCard
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RecipeMetaLine
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.ScrollToTopOnReselect
import app.aroma.ui.components.SecondaryButton
import app.aroma.ui.components.SectionTitle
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
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.mealTypeLabel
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
import app.aroma.ui.theme.ContentMaxWidth
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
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

/** The time of day Home greets for, and the meal its questions ask about, [asks], which a plan for today answers. */
enum class Greeting(val asks: MealType?) {
    Morning(MealType.Breakfast),
    Midday(MealType.Lunch),
    Afternoon(MealType.Dinner),
    Evening(MealType.Dinner),
    Night(null),
}

/** A recipe cooked lately that still waits for the user's rating; [stars] once tapped. */
data class RateReminder(
    val recipeId: String,
    val name: String,
    val photo: Photo?,
    val stars: Int? = null,
)

/**
 * The start page's state. [date] is today; [week] the plan of its calendar week, Monday to Sunday.
 * [suggestions] are recipes for [meal], or any recipes where the household has no category or tag
 * for it, the same all day; [quick] are ready in half an hour; [recent] are new in the collection.
 */
data class HomeUiState(
    val greeting: Greeting = Greeting.Afternoon,
    /** Who the greeting is for, and whose initial leads to the settings. */
    val name: String? = null,
    val date: LocalDate = LocalDate.now(),
    val week: List<MealPlanEntry> = emptyList(),
    val meal: Meal = Meal.Dinner,
    val suggestions: List<RecipeSummary> = emptyList(),
    val suggestionsForMeal: Boolean = false,
    val quick: List<RecipeSummary> = emptyList(),
    val recent: List<RecipeSummary> = emptyList(),
    /** What is still to buy on the shopping list in use. */
    val openItems: Int = 0,
    /** What the user said today they have at hand, for the box that finds what to cook with it. */
    val pantry: List<String> = emptyList(),
    /** What Home shows, as chosen in the settings. */
    val sections: Set<HomeSection> = HomeSection.SHOWN_BY_DEFAULT,
    val toRate: RateReminder? = null,
    /** Whether there is any recipe at all; without one, Home invites to the first. */
    val hasRecipes: Boolean = true,
    val isLoading: Boolean = true,
) {
    val weekStart: LocalDate get() = date.with(DayOfWeek.MONDAY)

    /** Today's meals, in the order of the day. */
    val todays: List<MealPlanEntry> get() = week.filter { it.date == date }.sortedBy { it.type.hour }

    /**
     * Whether the greeting may ask what there is to eat: today's plan has nothing for the meal the
     * time of day asks about. While the plan is still on its way, nobody knows, and it asks nothing.
     */
    val mayAsk: Boolean
        get() {
            val meal = greeting.asks ?: return false
            return (!isLoading || week.isNotEmpty()) && todays.none { it.type == meal }
        }
}

/**
 * Today's greeting: the day picks one of the [plain] greetings and those [asking] about a meal
 * together, so it changes from day to day and not within one. A question it may not ask, as the
 * plan has answered it, gives its place to a plain greeting; the plain ones stand whatever the plan.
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

/** [greeting] said to [name], the name on a line of its own: "Guten Abend," over "Lena", "Was gibt's heute Abend," over "Lena?". */
internal fun addressed(greeting: String, name: String?): String {
    val who = name?.trim()?.takeIf { it.isNotEmpty() } ?: return greeting
    val end = greeting.takeLastWhile { it in CLOSING }
    return greeting.dropLast(end.length) + ",\n" + who + end
}

/** What closes a greeting, and stays at its end after the name. */
private const val CLOSING = "?!.…"

data class HomeActions(
    val onSearch: () -> Unit = {},
    val onOpenRecipe: (String) -> Unit = {},
    val onCook: (String) -> Unit = {},
    val onRecipeMenu: (RecipeSummary) -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** All recipes for a meal, on a page under the given title. */
    val onShowMeal: (Meal, String) -> Unit = { _, _ -> },
    val onShowAllRecipes: () -> Unit = {},
    /** The plan, at a day of it, or at today. */
    val onOpenPlan: (LocalDate?) -> Unit = {},
    /** Plans a suggestion for today's meal. */
    val onPlanToday: (RecipeSummary) -> Unit = {},
    val onOpenShopping: () -> Unit = {},
    /** What can I cook: the recipes that go with what is at hand. */
    val onOpenPantry: () -> Unit = {},
    val onAddRecipe: () -> Unit = {},
    val onRateCooked: (Int) -> Unit = {},
    val onDismissReminder: () -> Unit = {},
)

/** Where in the day a meal comes, to tell today's next one. */
private val MealType.hour: Int
    get() =
        when (this) {
            MealType.Breakfast -> 0
            MealType.Lunch -> 1
            MealType.Snack -> 2
            MealType.Dinner, MealType.Side -> 3
            MealType.Dessert, MealType.Drink -> 4
        }

/**
 * The start page: the greeting, today's meal as a box to cook from, the week at a glance, the
 * shopping list where something is still to buy, and inspiration in three formats below, each
 * recipe only once on the page; the settings choose which of them it shows.
 */
@Composable
fun HomeScreen(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    ScrollToTopOnReselect(listState)
    val inspiration = remember(state.week, state.date, state.suggestions, state.quick, state.recent, state.sections) { state.inspiration() }
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomBarInset.current + EndSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "header") { HomeHeader(state, actions, Modifier.measure()) }
            when {
                state.isLoading -> {
                    item(key = "loading") { HomeLoading(Modifier.skeletonRow(this).measure()) }
                }

                !state.hasRecipes -> {
                    item(key = "first") {
                        EmptyState(
                            text = stringResource(R.string.home_first_recipe),
                            actionLabel = stringResource(R.string.recipes_add),
                            onAction = actions.onAddRecipe,
                            modifier = Modifier.animateOpenRow(this).measure(),
                        )
                    }
                }

                else -> {
                    val sections = state.sections
                    // Boxes stand 12 dp apart; the first under the head needs no more than the head leaves.
                    val today = HomeSection.Today in sections
                    val week = HomeSection.Week in sections
                    if (today) {
                        item(key = "today") {
                            TodayBox(
                                state = state,
                                suggestions = inspiration.forToday,
                                actions = actions,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .measure()
                                        .padding(horizontal = PageMargin),
                            )
                        }
                    }
                    if (week) {
                        item(key = "week") {
                            WeekBox(
                                state = state,
                                onOpenPlan = actions.onOpenPlan,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .measure()
                                        .padding(start = PageMargin, end = PageMargin, top = if (today) BoxGap else 0.dp),
                            )
                        }
                    }
                    val shopping = HomeSection.Shopping in sections && state.openItems > 0
                    if (shopping) {
                        item(key = "shopping") {
                            ShoppingBox(
                                open = state.openItems,
                                onOpen = actions.onOpenShopping,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .measure()
                                        .padding(start = PageMargin, end = PageMargin, top = if (today || week) BoxGap else 0.dp),
                            )
                        }
                    }
                    // Only for a collection that has recipes to find.
                    if (HomeSection.Pantry in sections && state.recent.isNotEmpty()) {
                        item(key = "pantry") {
                            PantryBox(
                                have = state.pantry,
                                onOpen = actions.onOpenPantry,
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .measure()
                                        .padding(
                                            start = PageMargin,
                                            end = PageMargin,
                                            top =
                                                if (today || week ||
                                                    shopping
                                                ) {
                                                    BoxGap
                                                } else {
                                                    0.dp
                                                },
                                        ),
                            )
                        }
                    }
                    item(key = "rate") {
                        RatePromptSlot(
                            state.toRate,
                            actions,
                            Modifier
                                .animateRow(this)
                                .measure(),
                        )
                    }
                    if (inspiration.ideas.isNotEmpty()) {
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
                                modifier =
                                    Modifier
                                        .animateRow(this)
                                        .measure(),
                            )
                        }
                    }
                    if (inspiration.quick.isNotEmpty()) {
                        item(key = "quick") {
                            Quick(
                                inspiration.quick,
                                actions,
                                Modifier
                                    .animateRow(this)
                                    .measure(),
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
                                    .measure(),
                            )
                        }
                    }
                }
            }
        }
        StatusBarEdge(scrolled = listState::scrolledBeneath)
    }
}

/** The page keeps a reading measure on wide screens. */
private fun Modifier.measure(): Modifier = widthIn(max = ContentMaxWidth).fillMaxWidth()

/** What the inspiration shows: suggestions for an unplanned today, the ideas, the quick ones and the newest, none twice. */
internal data class Inspiration(
    val forToday: List<RecipeSummary>,
    val ideas: List<RecipeSummary>,
    val quick: List<RecipeSummary>,
    val newest: RecipeSummary?,
)

/**
 * The page's recipes from the top down, each only once; a section that cannot show three gives way,
 * and the large one needs one. Today's planned meals come first and are shown in their box.
 */
internal fun HomeUiState.inspiration(): Inspiration {
    val seen = if (HomeSection.Today in sections) todays.mapNotNull { it.recipe?.id }.toMutableSet() else mutableSetOf()

    fun pick(from: List<RecipeSummary>, most: Int, least: Int): List<RecipeSummary> {
        val picked = from.filter { it.id !in seen }.distinctBy { it.id }.take(most)
        if (picked.size < least) return emptyList()
        seen += picked.map { it.id }
        return picked
    }
    // A section left out of Home leaves its recipes to the others.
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

/**
 * A greeting for the time of day, such as "Was gibt's heute Abend?", to the user by name where they
 * gave one, and today's date, with the search and the user's initial, the way to the settings, on
 * the right. Each time of day has a few greetings, and some ask about a meal, which they do only
 * while today's plan has none (see [greetingOf]).
 */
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
    val greeting =
        addressed(
            greetingOf(
                plain = stringArrayResource(plain).toList(),
                asking = asking?.let { stringArrayResource(it).toList() }.orEmpty(),
                date = state.date,
                mayAsk = state.mayAsk,
            ),
            state.name,
        )
    val locale = currentLocale()
    val date = remember(state.date, locale) { longDate(state.date, locale) }
    val buttons: @Composable () -> Unit = {
        IconButton(R.drawable.ic_search, stringResource(R.string.search_recipes_hint), actions.onSearch, place = IconButtonPlace.Header)
        ProfileButton(state.name, stringResource(R.string.settings_title), actions.onOpenSettings)
    }
    Column(modifier.padding(bottom = HeaderGap)) {
        // Beside the buttons the greeting may take two lines. Where it would take three, as a long
        // one does on the narrowest phones, the buttons stand in a row of their own above it, as a
        // pushed page's back button does.
        BoxWithConstraints {
            val measurer = rememberTextMeasurer()
            val style = AromaTheme.type.display
            val beside = maxWidth - PageMargin - (PageMargin - IconButtonReach) - Space.s8 - TouchTarget * 2
            val fits =
                with(LocalDensity.current) {
                    remember(greeting, style, beside) {
                        measurer
                            .measure(
                                greeting.breakable(),
                                style,
                                constraints = Constraints(maxWidth = beside.roundToPx()),
                            ).lineCount <= 2
                    }
                }
            if (fits) {
                LargeHeader(title = greeting, subtitle = { Subtitle(date) }) { buttons() }
            } else {
                LargeHeader(
                    title = greeting,
                    subtitle = { Subtitle(date) },
                    navigation = {
                        Row(
                            Modifier.fillMaxWidth().padding(end = PageMargin - IconButtonReach),
                            Arrangement.End,
                        ) { buttons() }
                    },
                )
            }
        }
    }
}

/** "Dienstag, 24. November" in German, "Tuesday, November 24" in English. */
private fun longDate(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern(if (locale.language == "de") "EEEE, d. MMMM" else "EEEE, MMMM d", locale))

/**
 * Today: the next meal planned, its photo across the top of the box, ready to cook, and the other
 * meals of the day as rows below. With nothing planned, three suggestions to plan for today. Once
 * one is planned, or the next meal is another, the box fades through to what it shows now while
 * the page glides to its new room.
 */
@Composable
private fun TodayBox(state: HomeUiState, suggestions: List<RecipeSummary>, actions: HomeActions, modifier: Modifier = Modifier) {
    val todays = state.todays
    val next = todays.firstOrNull { it.type.hour >= state.meal.mealType.hour } ?: todays.lastOrNull()
    AnimatedContent(
        // Whole, so the box on its way out still shows what it held.
        targetState = Today(next, if (next == null) emptyList() else todays - next, suggestions),
        contentKey = { it.next?.id },
        transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier,
        label = "today",
    ) { today ->
        val meal = today.next
        if (meal == null) NothingPlanned(today.suggestions, actions) else PlannedToday(meal, today.others, actions)
    }
}

/** What today's box shows: the [next] meal and the [others] of the day, or [suggestions] where nothing is planned. */
private data class Today(val next: MealPlanEntry?, val others: List<MealPlanEntry>, val suggestions: List<RecipeSummary>)

/** The next meal planned for today, its photo across the top of the box, and the other meals of the day under it. */
@Composable
private fun PlannedToday(next: MealPlanEntry, others: List<MealPlanEntry>, actions: HomeActions, modifier: Modifier = Modifier) {
    val recipe = next.recipe
    TonalBox(modifier, contentPadding = PaddingValues()) {
        if (recipe != null) {
            RecipeImage(
                image = recipe.photo,
                size = PhotoSize.Small,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(TODAY_PHOTO)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.home_open_recipe),
                        ) { actions.onOpenRecipe(recipe.id) }
                        // The photo is a button: TalkBack names it by its recipe.
                        .semantics { contentDescription = recipe.name },
            )
        }
        Column(Modifier.padding(BoxPadding)) {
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
                    Modifier.padding(top = Space.s12),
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

/** Today's other meals, with what they are and their time under the name. */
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

/** "Heute Abend": the meal as today names it. */
@Composable
private fun todayMealLabel(type: MealType): String =
    when (type) {
        MealType.Breakfast -> stringResource(R.string.home_today_breakfast)
        MealType.Lunch -> stringResource(R.string.home_today_lunch)
        MealType.Dinner -> stringResource(R.string.home_today_dinner)
        else -> stringResource(R.string.home_today_other, mealTypeLabel(type))
    }

/** Nothing planned for today: three suggestions as rows, each to plan with a tap one can feel. */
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
                        onLongClick = { actions.onRecipeMenu(recipe) },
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

/**
 * The week at a glance: seven columns from Monday, today's figure in an ink circle, a sage dot under
 * every day with something planned, past days faded. A day opens the plan there; the head, at today.
 */
@Composable
private fun WeekBox(state: HomeUiState, onOpenPlan: (LocalDate?) -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val planned = remember(state.week) { state.week.map { it.date }.toSet() }
    val days = remember(state.weekStart) { (0L until DAYS).map { state.weekStart.plusDays(it) } }
    TonalBox(modifier, contentPadding = PaddingValues(start = BoxPadding, end = BoxPadding, bottom = Space.s12)) {
        BoxHeader(
            title = stringResource(R.string.home_this_week),
            meta = days.count { it in planned }.let { count -> pluralStringResource(R.plurals.home_week_planned, count, count, DAYS) },
            chevron = true,
            modifier =
                Modifier
                    .heightIn(min = TouchTarget)
                    .clickable(role = Role.Button) { onOpenPlan(null) },
        )
        Row(Modifier.padding(top = Space.s4)) {
            days.forEach { day ->
                WeekDay(
                    day = day,
                    today = state.date,
                    planned = day in planned,
                    locale = locale,
                    onClick = { onOpenPlan(day) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private const val DAYS = 7L

/** One day of the week's strip: its short name over its figure, and a dot where something is planned. */
@Composable
private fun WeekDay(
    day: LocalDate,
    today: LocalDate,
    planned: Boolean,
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
        Box(
            Modifier
                .padding(top = Space.s4)
                .size(PlannedDot)
                .then(if (planned) Modifier.background(colors.accent, CircleShape) else Modifier),
        )
    }
}

/** Today's figure stands in a circle this large; a planned day has a dot this large under it. */
private val TodayCircle = 32.dp
private val PlannedDot = 4.dp

/**
 * Sets figures of [fontSize] with their middle on the middle of the space they get. Centring the
 * line instead would set them too high, as figures stand on the baseline, below the line's middle.
 */
private fun Modifier.figuresCentred(fontSize: TextUnit): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val middle = placeable[FirstBaseline] - fontSize.toPx() * FIGURE_HEIGHT / 2
        layout(width, height) { placeable.place((width - placeable.width) / 2, (height / 2f - middle).roundToInt()) }
    }

/** How high the serif's figures stand over the baseline, as a share of the type size. */
private const val FIGURE_HEIGHT = 0.7f

/** The shopping list, while something is still to buy on it. */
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

/**
 * What can I cook: a narrow box like the shopping list's, its jar at the head. Under its name, what the user
 * said today they have, "Mit Zucchini, Feta und Reis", or else what it is for.
 */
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

/** Ideas for today: a carousel of cards, the third cut by the edge so the row reads as more. */
@Composable
private fun Ideas(recipes: List<RecipeSummary>, actions: HomeActions, onShowAll: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = SectionGap)) {
        SectionTitle(
            title = stringResource(R.string.home_ideas),
            actionLabel = stringResource(R.string.action_show_all),
            onAction = onShowAll,
            modifier = Modifier.padding(bottom = SectionTitleGap),
        )
        val lines = rememberTitleLines(recipes.map { it.name }, CarouselCardWidth)
        LazyRow(
            contentPadding = PaddingValues(horizontal = PageMargin),
            horizontalArrangement = Arrangement.spacedBy(GridColumnGap),
        ) {
            items(recipes, key = { it.id }) { recipe ->
                RecipeCard(
                    recipe = recipe,
                    onClick = { actions.onOpenRecipe(recipe.id) },
                    onLongClick = { actions.onRecipeMenu(recipe) },
                    titleLines = lines,
                    modifier = Modifier.width(CarouselCardWidth),
                )
            }
        }
    }
}

/** Quick ones: three rows of recipes on the table in half an hour. */
@Composable
private fun Quick(recipes: List<RecipeSummary>, actions: HomeActions, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = SectionGap)) {
        SectionTitle(stringResource(R.string.home_quick), Modifier.padding(bottom = SectionTitleGap))
        Column(Modifier.padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(Space.s12)) {
            recipes.forEach { recipe ->
                RecipeRow(recipe = recipe, onClick = { actions.onOpenRecipe(recipe.id) }, onLongClick = { actions.onRecipeMenu(recipe) })
            }
        }
    }
}

/** The newest recipe in the collection, large: its photo across the page, its name, two lines of its headnote. */
@Composable
private fun Newest(recipe: RecipeSummary, actions: HomeActions, modifier: Modifier = Modifier) {
    Column(modifier.padding(top = SectionGap)) {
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
private const val NEWEST_PHOTO = 4f / 3f

/**
 * Holds the rate prompt. Answered or dismissed, the box fades where it stands and gives up its room
 * once it has all but faded, and the page below glides in. A new prompt takes its room at once and
 * fades in as the page glides aside. It only fades: it never grows or shrinks.
 */
@Composable
private fun RatePromptSlot(toRate: RateReminder?, actions: HomeActions, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = toRate,
        contentKey = { it?.recipeId },
        transitionSpec = { fadeIn(Motion.state()) togetherWith fadeOut(Motion.edge()) using roomAtOnce() },
        modifier = modifier.fillMaxWidth(),
        label = "ratePrompt",
    ) { reminder ->
        if (reminder != null) RatePrompt(reminder, actions)
    }
}

/**
 * The room of a box in Home's list that turns into another: taken at once where the new one is
 * taller, so the page glides aside as it fades in, and given up a moment into the fade where it is
 * shorter, so the page glides in over what has all but faded.
 */
private fun roomAtOnce(): SizeTransform =
    SizeTransform(clip = false) { initial, target -> if (target.height < initial.height) snap(Motion.EDGE / 2) else snap() }

/** Asks, without a notification, how the last recipe cooked turned out. */
@Composable
private fun RatePrompt(toRate: RateReminder, actions: HomeActions) {
    TonalBox(Modifier.padding(start = PageMargin, end = PageMargin, top = BoxGap), contentPadding = PaddingValues()) {
        Box {
            // As much room under the stars' ink as above the photo; their own targets take most of it.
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
                // The words keep clear of the close button; the stars may pass under it, so five fit on a small phone.
                Column(Modifier.weight(1f)) {
                    // The eyebrow over the recipe's name, as today's box sets its own.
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
                        // The stars' touch areas reach past the text column; the first star's ink stands on it.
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

/** The page's outline while it loads: today's box with its photo, and the week's. */
@Composable
private fun HomeLoading(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin)) {
        Skeleton(
            Modifier
                .fillMaxWidth()
                .aspectRatio(TODAY_PHOTO),
            shape = AromaTheme.shapes.box,
        )
        SkeletonLine(
            Modifier
                .padding(top = Space.s16)
                .fillMaxWidth(TITLE_SHARE),
        )
        Skeleton(
            Modifier
                .padding(top = BoxGap)
                .fillMaxWidth()
                .height(WeekSkeletonHeight),
            shape = AromaTheme.shapes.box,
        )
    }
}

private const val TITLE_SHARE = 0.6f
private val WeekSkeletonHeight = 120.dp
