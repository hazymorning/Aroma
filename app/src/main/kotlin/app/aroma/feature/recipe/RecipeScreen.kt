package app.aroma.feature.recipe

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.Quantities
import app.aroma.core.format.StepAmount
import app.aroma.core.format.StepMention
import app.aroma.core.format.StyledText
import app.aroma.core.format.ingredientsByStep
import app.aroma.core.model.NutritionKind
import app.aroma.core.model.NutritionValue
import app.aroma.core.model.Organizer
import app.aroma.core.model.Photo
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.core.model.RecipeNote
import app.aroma.core.model.Step
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSetup
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.feature.editor.ReworkJob
import app.aroma.feature.editor.WorkProgress
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.AromaMenuItem
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.ChoiceSheet
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.IngredientList
import app.aroma.ui.components.NARROW_NO_BREAK_SPACE
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RatingStars
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.Ribbon
import app.aroma.ui.components.RibbonSize
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.StatusBarOverPhoto
import app.aroma.ui.components.StepTexts
import app.aroma.ui.components.Stepper
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.ratingDescription
import app.aroma.ui.components.recipeTimeText
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.components.rememberRichText
import app.aroma.ui.components.rememberStepText
import app.aroma.ui.components.rememberStepTexts
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.totalTime
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.Glyph
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.SubtitleGap
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.tabular
import java.net.URI
import java.util.Locale

/**
 * [userRating] is the user's own, and [translate] is the last choice for reworks.
 * [sendsTo] is the AI still to be disclosed before the first rework.
 */
data class RecipeUiState(
    val recipe: Recipe? = null,
    val scale: Double = 1.0,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val amountsInSteps: Boolean = false,
    val checkedIngredients: Set<Int> = emptySet(),
    val isFavorite: Boolean = false,
    val userRating: Double? = null,
    val isLoading: Boolean = true,
    val error: AromaError? = null,
    val confirmed: QuickAction? = null,
    val aiAvailable: Boolean = false,
    val sendsTo: AiSetup? = null,
    val translate: Boolean = false,
    val rework: ReworkJob? = null,
)

/** Action bar shortcuts; [RecipeUiState.confirmed] marks an action that just succeeded. */
enum class QuickAction { Plan, Shop }

data class RecipeActions(
    val onBack: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onRate: (Int) -> Unit = {},
    val onScaleChange: (Double) -> Unit = {},
    val onMeasuresChange: (MeasureSystem) -> Unit = {},
    val onToggleIngredient: (Int) -> Unit = {},
    val onAddToShoppingList: () -> Unit = {},
    val onAddToMealPlan: () -> Unit = {},
    val onStartCooking: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onDelete: () -> Unit = {},
    val onOrganize: () -> Unit = {},
    val onAddToCookbook: () -> Unit = {},
    val onRework: (translate: Boolean) -> Unit = {},
)

private const val HERO_KEY = "hero"
private const val TITLE_KEY = "title"
private const val PHOTO_KEY = "photo"
private const val INGREDIENTS_KEY = "ingredients"

/** Across a wide window the hero takes at most [HERO_MAX_SHARE] of the window's height. */
private const val HERO_RATIO = 4f / 3f
private const val HERO_MAX_SHARE = 0.6f

/** Plate glyph shown when the hero photo is missing. */
private val HeroPlateSize = 48.dp

/** Top shade that keeps the status bar and buttons legible on light photos. */
private val PhotoShadeHeight = 120.dp

/** Shade alpha at the top edge, fading out by [PhotoShadeHeight]. */
private const val PHOTO_SHADE = 0.45f

/** About as tall as a title of two lines with its byline. */
private val TitlePhotoWidth = 120.dp

/** [onTop] is false while another page transitions in, which then owns the status bar style. */
@Composable
fun RecipeScreen(state: RecipeUiState, actions: RecipeActions, modifier: Modifier = Modifier, onTop: Boolean = true) {
    val window = LocalWindowLayout.current
    val recipe = state.recipe
    // Ingredients beside the steps, where there are ingredients to show.
    val twoPanes = window.twoPanes && recipe?.ingredients?.isEmpty() != true
    // A short window has no height for the photo across the page, so it stands small beside the title.
    val photoBesideTitle = window.shortHeight
    val heroLayout = !twoPanes && !photoBesideTitle
    val hero = heroLayout && recipe?.photo != null
    // What is read: the whole page in one column, or the pane beside the ingredients. The two lists key their
    // items alike, so the part being read stays in view when the window changes from one layout to the other.
    val reading = rememberLazyListState()
    val ingredients = rememberLazyListState()
    var rateOpen by rememberSaveable { mutableStateOf(false) }
    var reworkOpen by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    val barBottom = WindowInsets.pageTop.getTop(density) + with(density) { TopBarHeight.roundToPx() }
    // Without a photo the title leads the page, as on any pushed page.
    val leadKey = if (hero) HERO_KEY else TITLE_KEY
    // Collapse the head once the lead item has scrolled under it.
    val scrolledAway by remember(reading, barBottom, leadKey) {
        derivedStateOf { reading.bottomOf(leadKey)?.let { it <= barBottom } ?: (reading.firstVisibleItemIndex > 0) }
    }
    val collapsed = if (recipe != null) scrolledAway else !state.isLoading
    val overPhoto = if (recipe != null) hero && !scrolledAway else state.isLoading && heroLayout
    val menu =
        PageMenu(
            // One rework at a time; the next is offered only after the last outcome was shown.
            onRework = { reworkOpen = true }.takeIf { state.aiAvailable && state.rework == null },
            onRate = { rateOpen = true },
            onDelete = { confirmDelete = true },
        )
    val steps = rememberSteps(recipe, state)
    val heroMaxHeight = LocalWindowInfo.current.containerDpSize.height * HERO_MAX_SHARE
    BoxWithConstraints(modifier.fillMaxSize()) {
        // Two panes take their widths from the page's; one column keeps to the reading width.
        val panes = if (twoPanes) Panes.of(maxWidth) else null
        Crossfade(pageShown(state), animationSpec = Motion.state(), label = "recipePage") { shown ->
            when {
                shown == PageShown.Recipe && recipe != null -> {
                    if (panes != null) {
                        TwoPanes(
                            panes,
                            start = {
                                IngredientsPane(recipe, state, actions, ingredients, photo = recipe.photo.takeUnless { photoBesideTitle })
                            },
                            end = {
                                LazyColumn(
                                    state = reading,
                                    contentPadding = PaddingValues(bottom = actionBarInset() + EndSpace),
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    // The head's room, keyed as the photo that leads one column, so a page at
                                    // its top stays at its top when the window changes between the layouts.
                                    item(key = HERO_KEY) { Spacer(Modifier.windowInsetsPadding(WindowInsets.pageTop).height(TopBarHeight)) }
                                    recipeBody(
                                        recipe,
                                        state,
                                        actions,
                                        steps,
                                        titleTop = NavigationGap,
                                        titlePhoto = recipe.photo.takeIf { photoBesideTitle },
                                        withIngredients = false,
                                    )
                                }
                            },
                        )
                    } else {
                        LazyColumn(
                            state = reading,
                            contentPadding = PaddingValues(bottom = actionBarInset() + EndSpace),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            item(key = HERO_KEY) {
                                if (hero) {
                                    Hero(
                                        recipe,
                                        saved = state.isFavorite,
                                        onUnsave = actions.onToggleFavorite,
                                        maxHeight = heroMaxHeight,
                                        scrolled = { if (reading.firstVisibleItemIndex == 0) reading.firstVisibleItemScrollOffset else 0 },
                                    )
                                } else {
                                    PageButtons(actions.onBack) {
                                        SaveButton(state.isFavorite, actions.onToggleFavorite, IconButtonPlace.Header)
                                        MoreMenu(actions, menu, IconButtonPlace.Header)
                                    }
                                }
                            }
                            recipeBody(
                                recipe,
                                state,
                                actions,
                                steps,
                                // Without a photo, right under the buttons as on any pushed page.
                                titleTop = if (hero) Space.s24 else NavigationGap,
                                titlePhoto = recipe.photo.takeIf { photoBesideTitle },
                                withIngredients = true,
                            )
                        }
                    }
                }

                shown == PageShown.Outline -> {
                    RecipeLoading(panes, photo = !photoBesideTitle, heroMaxHeight = heroMaxHeight, onBack = actions.onBack)
                }

                shown == PageShown.Error && state.error != null -> {
                    ErrorState(
                        state.error,
                        modifier =
                            Modifier
                                .windowInsetsPadding(WindowInsets.pageTop)
                                .padding(top = TopBarHeight + HeaderTop),
                    )
                }
            }
        }
        if (panes != null) {
            PanesHead(
                recipe,
                titleShown = recipe != null && scrolledAway,
                raised = ingredients.canScrollBackward || reading.canScrollBackward,
                saved = state.isFavorite,
                actions = actions,
                menu = menu,
                width = panes.total,
            )
        } else {
            RecipeHead(recipe, collapsed, overPhoto, state.isFavorite, actions, menu, scrolled = reading::scrolledBeneath)
        }
        if (recipe != null) {
            RecipeActionBar(
                canShop = recipe.ingredients.isNotEmpty(),
                canCook = recipe.steps.isNotEmpty(),
                confirmed = state.confirmed,
                actions = actions,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    // Light status icons over the photo, dropped as soon as the page leaves so the incoming page sets its own.
    StatusBarOverPhoto(overPhoto && onTop)
    if (rateOpen && recipe != null) {
        RatingSheet(rating = state.userRating, onRate = actions.onRate, onDismiss = { rateOpen = false })
    }
    if (reworkOpen && recipe != null) {
        ReworkSheet(translate = state.translate, sendsTo = state.sendsTo, onRework = actions.onRework, onDismiss = { reworkOpen = false })
    }
    if (confirmDelete && recipe != null) {
        AromaAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.recipe_delete_title),
            text = stringResource(R.string.recipe_delete_message, recipe.name),
            confirmLabel = stringResource(R.string.action_delete),
            onConfirm = {
                confirmDelete = false
                actions.onDelete()
            },
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
        )
    }
}

private enum class PageShown { Recipe, Outline, Error, Nothing }

private fun pageShown(state: RecipeUiState): PageShown =
    when {
        state.recipe != null -> PageShown.Recipe
        state.isLoading -> PageShown.Outline
        state.error != null -> PageShown.Error
        else -> PageShown.Nothing
    }

private fun LazyListState.bottomOf(key: Any): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let { it.offset + it.size }

/** Menu actions that open UI on this page; [onRework] is null when unavailable. */
private class PageMenu(val onRework: (() -> Unit)?, val onRate: () -> Unit, val onDelete: () -> Unit)

/** Step [texts] and the ingredient lines each step [uses]. */
private class Steps(val texts: StepTexts, val uses: List<List<String>>)

@Composable
private fun rememberSteps(recipe: Recipe?, state: RecipeUiState): Steps {
    val locale = currentLocale()
    // Scaled and converted like the ingredient list above.
    val uses =
        remember(recipe, state.scale, state.measures, locale) {
            if (recipe == null) return@remember emptyList()
            val lines =
                recipe.ingredients.map { ingredient ->
                    val line = IngredientFormatter.format(ingredient, state.scale, locale, state.measures)
                    // Matches the list, with the note after a comma.
                    listOfNotNull(line.measureText(NARROW_NO_BREAK_SPACE), line.text, line.note?.let { ", $it" })
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                        .replace(" ,", ",")
                }
            recipe.ingredientsByStep(locale).map { used -> used.mapNotNull(lines::getOrNull) }
        }
    val texts = rememberStepTexts(recipe, state.scale, state.measures, state.amountsInSteps)
    return remember(texts, uses) { Steps(texts, uses) }
}

/** Buttons float over the photo, where the saved ribbon replaces the save button, until the head collapses. */
@Composable
private fun RecipeHead(
    recipe: Recipe?,
    collapsed: Boolean,
    overPhoto: Boolean,
    saved: Boolean,
    actions: RecipeActions,
    menu: PageMenu,
    scrolled: () -> Float,
) {
    // Without a photo, the status bar gets a paper backdrop until the head collapses.
    if (!collapsed && !overPhoto) StatusBarEdge(scrolled)
    AnimatedVisibility(visible = collapsed, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        TopBar(
            title = recipe?.name.orEmpty(),
            collapsed = true,
            raised = true,
            navigation = { BackButton(actions.onBack) },
        ) {
            if (recipe != null) {
                SaveButton(saved, actions.onToggleFavorite, IconButtonPlace.Header)
                MoreMenu(actions, menu, IconButtonPlace.Header)
            }
        }
    }
    AnimatedVisibility(visible = overPhoto && !collapsed, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.pageTop)
                // Same height and column as the collapsed head, so the buttons stay put when it appears.
                .height(TopBarHeight)
                .wrapContentWidth()
                .pageColumn()
                .padding(horizontal = PageMargin - IconButtonReach),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), actions.onBack, place = IconButtonPlace.Photo)
            Spacer(Modifier.weight(1f))
            if (recipe != null) {
                AnimatedVisibility(visible = !saved, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
                    SaveButton(saved = false, onToggle = actions.onToggleFavorite, place = IconButtonPlace.Photo)
                }
                MoreMenu(actions, menu, IconButtonPlace.Photo)
            }
        }
    }
}

/** Over both panes from the start: back, save and more stay in reach, and the title shows once the page's own has gone. */
@Composable
private fun PanesHead(
    recipe: Recipe?,
    titleShown: Boolean,
    raised: Boolean,
    saved: Boolean,
    actions: RecipeActions,
    menu: PageMenu,
    width: Dp,
) {
    TopBar(
        title = recipe?.name.orEmpty(),
        collapsed = true,
        raised = raised,
        columnWidth = width,
        titleShown = titleShown,
        navigation = { BackButton(actions.onBack) },
    ) {
        if (recipe != null) {
            SaveButton(saved, actions.onToggleFavorite, IconButtonPlace.Header)
            MoreMenu(actions, menu, IconButtonPlace.Header)
        }
    }
}

/** The [photo] and the ingredients, scrolling on their own, so they stay in view while the steps are read. */
@Composable
private fun IngredientsPane(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    list: LazyListState,
    photo: Photo?,
) {
    val head = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = head, bottom = navigation + EndSpace),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (photo != null) {
            item(key = PHOTO_KEY) {
                RecipeImage(
                    image = photo,
                    size = PhotoSize.Full,
                    placeholder = PhotoSize.Small,
                    shape = AromaTheme.shapes.box,
                    fallbackIconSize = HeroPlateSize,
                    modifier =
                        Modifier
                            .padding(start = PageMargin, end = PageMargin, top = NavigationGap)
                            .fillMaxWidth()
                            .aspectRatio(HERO_RATIO),
                )
            }
        }
        item(key = INGREDIENTS_KEY) {
            Ingredients(
                recipe,
                state,
                actions,
                Modifier.padding(start = PageMargin, end = PageMargin, top = if (photo != null) Space.s24 else NavigationGap),
            )
        }
    }
}

/**
 * Back, then the [trailing] save and more, for a recipe without a photo across the page, laid out like a pushed
 * page's header and in the column of the collapsed head.
 */
@Composable
private fun PageButtons(onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.pageTop)
            .height(TopBarHeight)
            .wrapContentWidth()
            .pageColumn()
            .padding(horizontal = PageMargin - IconButtonReach),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

/** Haptic confirmation only when saving, not when unsaving. */
@Composable
private fun SaveButton(saved: Boolean, onToggle: () -> Unit, place: IconButtonPlace) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        icon = if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
        contentDescription = stringResource(if (saved) R.string.action_unfavorite else R.string.action_favorite),
        onClick = {
            if (!saved) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onToggle()
        },
        place = place,
    )
}

/** Management actions that cooking does not need. */
@Composable
private fun MoreMenu(actions: RecipeActions, menu: PageMenu, place: IconButtonPlace) {
    var open by remember { mutableStateOf(false) }
    val choose: (() -> Unit) -> Unit = { action ->
        open = false
        action()
    }
    Box {
        IconButton(R.drawable.ic_more_horiz, stringResource(R.string.action_more), onClick = { open = true }, place = place)
        AromaDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            AromaMenuItem(stringResource(R.string.action_edit), R.drawable.ic_edit, { choose(actions.onEdit) })
            AromaMenuItem(stringResource(R.string.organizers_title), R.drawable.ic_tag, { choose(actions.onOrganize) })
            AromaMenuItem(stringResource(R.string.recipe_add_to_cookbook), R.drawable.ic_book_add, { choose(actions.onAddToCookbook) })
            AromaMenuItem(stringResource(R.string.recipe_rate), R.drawable.ic_star, { choose(menu.onRate) })
            menu.onRework?.let { AromaMenuItem(stringResource(R.string.recipe_rework), R.drawable.ic_sparkle, { choose(it) }) }
            AromaMenuItem(stringResource(R.string.action_share), R.drawable.ic_share, { choose(actions.onShare) })
            AromaMenuItem(stringResource(R.string.action_delete), R.drawable.ic_delete, { choose(menu.onDelete) }, destructive = true)
        }
    }
}

/** Cooking is the primary action; plan and shop are icons that show a check with haptics once done. */
@Composable
private fun RecipeActionBar(
    canShop: Boolean,
    canCook: Boolean,
    confirmed: QuickAction?,
    actions: RecipeActions,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(confirmed) {
        if (confirmed != null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
    }
    BottomActionBar(
        primary = { width ->
            PrimaryButton(
                text = stringResource(R.string.recipe_start_cooking),
                onClick = actions.onStartCooking,
                icon = R.drawable.ic_cooking,
                enabled = canCook,
                modifier = width,
            )
        },
        modifier = modifier,
        leading = {
            IconButton(
                icon = R.drawable.ic_calendar_add,
                contentDescription = stringResource(R.string.recipe_action_plan),
                onClick = actions.onAddToMealPlan,
                place = IconButtonPlace.Bar,
                confirmed = confirmed == QuickAction.Plan,
            )
            if (canShop) {
                IconButton(
                    icon = R.drawable.ic_basket,
                    contentDescription = stringResource(R.string.recipe_action_shop),
                    onClick = actions.onAddToShoppingList,
                    place = IconButtonPlace.Bar,
                    confirmed = confirmed == QuickAction.Shop,
                )
            }
        },
    )
}

/**
 * Parallax photo whose saved ribbon replaces the save button; tapping the ribbon unsaves.
 * [scrolled] is read in the draw phase to avoid recomposition, and reduced motion turns parallax off.
 */
@Composable
private fun Hero(
    recipe: Recipe,
    saved: Boolean,
    onUnsave: () -> Unit,
    maxHeight: Dp,
    scrolled: () -> Int,
) {
    val statusBar = with(LocalDensity.current) { WindowInsets.pageTop.getTop(this).toDp() }
    val parallax = if (reducedMotion()) 0f else Motion.PARALLAX
    Box(
        Modifier
            .photoSize(HERO_RATIO, maxHeight)
            .clipToBounds(),
    ) {
        RecipeImage(
            image = recipe.photo,
            size = PhotoSize.Full,
            placeholder = PhotoSize.Small,
            fallbackIconSize = HeroPlateSize,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = scrolled() * parallax },
        )
        val scrim = AromaTheme.colors.scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(PhotoShadeHeight)
                .background(Brush.verticalGradient(listOf(scrim.copy(alpha = PHOTO_SHADE), Color.Transparent))),
        )
        // In the column the head keeps to, so the ribbon takes the save button's place.
        Box(
            Modifier
                .fillMaxWidth()
                .wrapContentWidth()
                .pageColumn(),
        ) {
            Ribbon(
                saved = saved,
                size = RibbonSize.Hero,
                animated = true,
                // Extends through the status bar to the photo's edge, keeping the hero length below it.
                hang = statusBar,
                onClick = onUnsave,
                onClickLabel = stringResource(R.string.action_unfavorite),
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = RibbonEnd),
            )
        }
    }
}

/** Centres the ribbon on the save button's slot, left of the menu button. */
private val RibbonEnd = PageMargin - IconButtonReach + TouchTarget + (TouchTarget - RibbonSize.Hero.size.width) / 2

/**
 * The page from the title on, [titleTop] under what leads it, with [titlePhoto] beside the title. The ingredients
 * come in this list [withIngredients]; beside it, they have their own pane.
 */
private fun LazyListScope.recipeBody(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    steps: Steps,
    titleTop: Dp,
    titlePhoto: Photo?,
    withIngredients: Boolean,
) {
    item(key = TITLE_KEY) {
        TitleBlock(
            recipe = recipe,
            rating = state.userRating,
            onOpenUrl = actions.onOpenUrl,
            photo = titlePhoto,
            modifier =
                Modifier
                    .pageColumn()
                    .padding(top = titleTop),
        )
    }
    state.rework?.takeIf { it.outcome == null }?.let { job ->
        item(key = "rework") {
            Column(
                Modifier
                    .pageColumn()
                    .padding(start = PageMargin, end = PageMargin, top = Space.s24),
            ) {
                WorkProgress(job.steps, job.startedAt, stringResource(R.string.recipe_rework_running), Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.recipe_rework_progress_hint),
                    style = AromaTheme.type.bodySmall,
                    modifier = Modifier.padding(top = Space.s12),
                )
            }
        }
    }
    if (recipe.description.isNotBlank()) {
        item(key = "headnote") {
            Text(
                text = rememberRichText(recipe.description),
                style = AromaTheme.type.headnote,
                modifier =
                    Modifier
                        .pageColumn()
                        .padding(start = PageMargin, end = PageMargin, top = Space.s16),
            )
        }
    }
    item(key = "facts") {
        Facts(
            recipe,
            Modifier
                .pageColumn()
                .padding(start = PageMargin, end = PageMargin, top = Space.s24),
        )
    }
    if (withIngredients && recipe.ingredients.isNotEmpty()) {
        item(key = INGREDIENTS_KEY) {
            Ingredients(
                recipe,
                state,
                actions,
                Modifier
                    .pageColumn()
                    .padding(start = PageMargin, end = PageMargin, top = SectionGap),
            )
        }
    }
    if (recipe.steps.isNotEmpty()) {
        item(key = "stepsHead") {
            SectionTitle(
                stringResource(R.string.recipe_steps),
                Modifier
                    .pageColumn()
                    .padding(top = SectionGap, bottom = SectionTitleGap),
            )
        }
        itemsIndexed(recipe.steps, key = { index, step -> step.id ?: "step$index" }) { index, step ->
            StepItem(
                index = index,
                step = step,
                text = steps.texts.textOf(index, step),
                amounts = steps.texts.amountsOf(index),
                uses = if (state.ingredientsInSteps == IngredientsInSteps.None) emptyList() else steps.uses.getOrNull(index).orEmpty(),
                mentions = steps.texts.mentionsOf(index),
                checked = state.checkedIngredients,
                onToggle = actions.onToggleIngredient,
                modifier =
                    Modifier
                        .pageColumn()
                        .padding(top = if (index == 0) 0.dp else Space.s24),
            )
        }
    }
    if (recipe.notes.isNotEmpty()) {
        item(key = "notes") { Notes(recipe.notes, Modifier.pageColumn()) }
    }
    if (recipe.nutrition.isNotEmpty()) {
        item(key = "nutrition") { Nutrition(recipe.nutrition, Modifier.pageColumn()) }
    }
}

/** Name, byline and the user's stars; a short window puts the [photo] small beside them. */
@Composable
private fun TitleBlock(
    recipe: Recipe,
    rating: Double?,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    photo: Photo? = null,
) {
    Row(modifier.padding(horizontal = PageMargin)) {
        Column(Modifier.weight(1f)) {
            Text(
                recipe.name,
                style = AromaTheme.type.recipeTitle,
                modifier = Modifier.semantics { heading() },
            )
            Byline(recipe.categories, recipe.tags, recipe.sourceUrl, onOpenUrl, Modifier.padding(top = SubtitleGap))
            if (rating != null) Stars(rating, Modifier.padding(top = Space.s8))
        }
        if (photo != null) {
            RecipeImage(
                image = photo,
                size = PhotoSize.Small,
                shape = AromaTheme.shapes.cardImage,
                modifier =
                    Modifier
                        .padding(start = Space.s16)
                        .width(TitlePhotoWidth)
                        .aspectRatio(HERO_RATIO),
            )
        }
    }
}

/** E.g. "Backen · Weihnachten · Plätzchen · chefkoch.de ↗"; the source link wraps as a whole, never mid-domain. */
@Composable
private fun Byline(
    categories: List<Organizer>,
    tags: List<Organizer>,
    sourceUrl: String?,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val kinds = remember(categories, tags) { (categories.take(1) + tags.take(TAGS_SHOWN)).map { it.name } }
    val host = remember(sourceUrl) { sourceUrl?.let(::sourceHost) }
    if (kinds.isEmpty() && host == null) return
    FlowRow(modifier, itemVerticalAlignment = Alignment.CenterVertically) {
        if (kinds.isNotEmpty()) {
            Text(kinds.joinToString(SEPARATOR) + if (host != null) SEPARATOR else "", style = AromaTheme.type.subtitle)
        }
        if (host != null && sourceUrl != null) SourceLink(host, onClick = { onOpenUrl(sourceUrl) })
    }
}

@Composable
private fun SourceLink(host: String, onClick: () -> Unit) {
    val accent = AromaTheme.colors.accent
    Row(
        Modifier
            .clip(AromaTheme.shapes.round)
            .clickable(onClickLabel = stringResource(R.string.recipe_open_source), role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(host, style = AromaTheme.type.subtitle, color = accent, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        Icon(
            painterResource(R.drawable.ic_arrow_up_right),
            contentDescription = null,
            tint = accent,
            modifier =
                Modifier
                    .padding(start = Space.s4)
                    .size(Glyph.meta),
        )
    }
}

private const val TAGS_SHOWN = 2

private fun sourceHost(url: String): String? = runCatching { URI(url).host?.removePrefix("www.") }.getOrNull()?.takeIf { it.isNotBlank() }

@Composable
private fun Stars(rating: Double, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val description = ratingDescription(rating)
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RatingStars(rating, Modifier.clearAndSetSemantics {})
        Text(
            text = remember(rating, locale) { "%.1f".format(locale, rating) },
            style = AromaTheme.type.meta,
            modifier =
                Modifier
                    .padding(start = Space.s8)
                    .clearAndSetSemantics {},
        )
    }
}

private data class Fact(
    @param:DrawableRes val icon: Int,
    val value: String,
    val label: String,
)

/** Known times side by side; the box is omitted when none is known. */
@Composable
private fun Facts(recipe: Recipe, modifier: Modifier = Modifier) {
    val bakes = remember(recipe.name, recipe.categories, recipe.tags) { recipe.bakes() }
    val facts =
        listOfNotNull(
            recipeTimeText(recipe.prepTime)?.let { Fact(R.drawable.ic_utensils, it, stringResource(R.string.recipe_prep_time)) },
            recipeTimeText(recipe.cookTime)?.let {
                Fact(R.drawable.ic_flame, it, stringResource(if (bakes) R.string.recipe_bake_time else R.string.recipe_cook_time))
            },
            recipeTimeText(totalTime(recipe.totalTime, recipe.prepTime, recipe.cookTime))?.let {
                Fact(R.drawable.ic_clock, it, stringResource(R.string.recipe_total_time))
            },
        )
    if (facts.isEmpty()) return
    TonalBox(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s12)) {
            facts.forEach { fact ->
                Column(
                    Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Icon(
                        painterResource(fact.icon),
                        contentDescription = null,
                        tint = AromaTheme.colors.inkSecondary,
                        modifier = Modifier.size(Glyph.control),
                    )
                    Text(fact.value, style = AromaTheme.type.label.tabular(), modifier = Modifier.padding(top = Space.s8))
                    Text(fact.label, style = AromaTheme.type.meta)
                }
            }
        }
    }
}

@Composable
private fun Ingredients(recipe: Recipe, state: RecipeUiState, actions: RecipeActions, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val rows = rememberIngredientRows(recipe, state.scale, state.measures)
    val yields = remember(recipe.servings, recipe.yieldText) { RecipeYield(recipe.servings, recipe.yieldText) }
    Column(modifier) {
        // With large text the stepper moves under the title rather than squeezing it.
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.s8),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.recipe_ingredients),
                style = AromaTheme.type.section,
                modifier = Modifier.semantics { heading() },
            )
            Stepper(
                label = servingsLabel(recipe.servings, state.scale, locale, yields.stepperUnit),
                onDecrease = { actions.onScaleChange(Servings.step(recipe.servings, state.scale, -1)) },
                onIncrease = { actions.onScaleChange(Servings.step(recipe.servings, state.scale, +1)) },
                canDecrease = Servings.canDecrease(recipe.servings, state.scale),
            )
        }
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            yields.line(state.scale, locale)?.let { Text(it + SEPARATOR, style = AromaTheme.type.meta) }
            MeasuresLink(state.measures, actions.onMeasuresChange)
        }
        IngredientList(
            rows = rows,
            checked = state.checkedIngredients,
            onToggle = actions.onToggleIngredient,
            modifier = Modifier.padding(top = SectionTitleGap),
        )
        if (recipe.tools.isNotEmpty()) Tools(recipe.tools)
    }
}

/** Shown under the ingredients, styled like an ingredient group. */
@Composable
private fun Tools(tools: List<Organizer>, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = stringResource(R.string.recipe_tools),
            style = AromaTheme.type.groupLabel,
            modifier =
                Modifier
                    .padding(top = Space.s24, bottom = Space.s8)
                    .semantics { heading() },
        )
        Text(text = tools.joinToString(", ") { it.name }, style = AromaTheme.type.body)
    }
}

/** Inline "Units: as written" link that opens the measure choices in a sheet. */
@Composable
private fun MeasuresLink(system: MeasureSystem, onSelect: (MeasureSystem) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextAction(
        text = stringResource(R.string.measures_link, stringResource(system.shortLabelRes())),
        onClick = { open = true },
        inline = true,
    )
    if (open) {
        ChoiceSheet(
            title = stringResource(R.string.measures_title),
            options = MeasureSystem.entries,
            selected = system,
            optionLabel = { stringResource(it.labelRes()) },
            onSelect = onSelect,
            onDismiss = { open = false },
        )
    }
}

/** Short labels that fit inside the link's sentence. */
private fun MeasureSystem.shortLabelRes(): Int =
    when (this) {
        MeasureSystem.AsWritten -> R.string.measures_short_as_written
        MeasureSystem.Metric -> R.string.measures_short_metric
        MeasureSystem.US -> R.string.measures_short_us
    }

/** Scaled servings ("4 Portionen"), or in the yield's [unit] ("1 Blech"); without servings, the scale factor. */
@Composable
@ReadOnlyComposable
fun servingsLabel(baseServings: Double, scale: Double, locale: Locale, unit: String? = null): String {
    if (baseServings <= 0) {
        val text = Quantities.display(scale, preferFraction = true, locale = locale)?.toPlainText() ?: "1"
        return stringResource(R.string.recipe_multiplier, text)
    }
    val target = baseServings * scale
    val count = Math.round(target).toInt()
    val text = Quantities.display(target, preferFraction = false, locale = locale)?.toPlainText() ?: count.toString()
    return if (unit != null) "$text$NARROW_NO_BREAK_SPACE$unit" else pluralStringResource(R.plurals.servings, count, text)
}

/** Tapping an ingredient's name in the step ticks it off, like tapping its line. */
@Composable
private fun StepItem(
    index: Int,
    step: Step,
    text: StyledText,
    amounts: List<StepAmount>,
    uses: List<String>,
    mentions: List<StepMention>,
    checked: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val number = stringResource(R.string.editor_step, index + 1)
    Row(modifier.padding(horizontal = PageMargin)) {
        Text(
            text = (index + 1).toString(),
            style = AromaTheme.type.numeral,
            color = AromaTheme.colors.inkSecondary,
            modifier =
                Modifier
                    .width(StepNumberWidth)
                    .alignByBaseline()
                    .semantics { contentDescription = number },
        )
        Column(
            Modifier
                .weight(1f)
                .alignByBaseline(),
        ) {
            if (!step.title.isNullOrBlank()) {
                Text(step.title, style = AromaTheme.type.label, modifier = Modifier.padding(bottom = EyebrowGap))
            }
            Text(
                text =
                    rememberStepText(text, amounts, mentions = mentions, checked = checked, onIngredient = onToggle),
                style = AromaTheme.type.body,
            )
            // List what the step uses so it can be followed without scrolling up.
            if (uses.isNotEmpty()) {
                Text(text = uses.joinToString(SEPARATOR), style = AromaTheme.type.meta, modifier = Modifier.padding(top = Space.s8))
            }
        }
    }
}

/** Fits two digits. */
private val StepNumberWidth = 40.dp

@Composable
private fun Notes(notes: List<RecipeNote>, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_notes), Modifier.padding(top = SectionGap, bottom = SectionTitleGap))
        notes.forEachIndexed { index, note ->
            Column(Modifier.padding(start = PageMargin, end = PageMargin, top = if (index == 0) 0.dp else Space.s24)) {
                if (note.title.isNotBlank()) {
                    // Same gap as a step title.
                    Text(note.title, style = AromaTheme.type.label, modifier = Modifier.padding(bottom = EyebrowGap))
                }
                Text(text = rememberRichText(note.text), style = AromaTheme.type.body)
            }
        }
    }
}

@Composable
private fun Nutrition(values: List<NutritionValue>, modifier: Modifier = Modifier) {
    Column(modifier) {
        SectionTitle(stringResource(R.string.recipe_nutrition), Modifier.padding(top = SectionGap, bottom = SectionTitleGap))
        values.forEach { value ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = NutritionRowHeight)
                    .padding(horizontal = PageMargin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = nutritionLabel(value.kind),
                    style = AromaTheme.type.body,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.weight(1f),
                )
                val amount = value.value.trim()
                Text(
                    text = if (amount.toDoubleOrNull() != null) "$amount$NARROW_NO_BREAK_SPACE${value.kind.defaultUnit}" else amount,
                    style = AromaTheme.type.label.tabular(),
                )
            }
        }
    }
}

/** Matches an ingredient row's height. */
private val NutritionRowHeight = 40.dp

@Composable
@ReadOnlyComposable
private fun nutritionLabel(kind: NutritionKind): String =
    stringResource(
        when (kind) {
            NutritionKind.Calories -> R.string.nutrition_calories
            NutritionKind.Protein -> R.string.nutrition_protein
            NutritionKind.Fat -> R.string.nutrition_fat
            NutritionKind.SaturatedFat -> R.string.nutrition_saturated_fat
            NutritionKind.Carbohydrates -> R.string.nutrition_carbohydrates
            NutritionKind.Sugar -> R.string.nutrition_sugar
            NutritionKind.Fiber -> R.string.nutrition_fiber
            NutritionKind.Sodium -> R.string.nutrition_sodium
            NutritionKind.Cholesterol -> R.string.nutrition_cholesterol
        },
    )

private val TitleSkeletonHeight = 32.dp
private val FactsSkeletonHeight = 96.dp
private const val TITLE_SHARE = 0.8f
private const val BYLINE_SHARE = 0.5f

/**
 * The page's shape while it loads: in one column the [photo] across the page, or the back button where a page
 * without one has it; in two [panes] the photo and the ingredients beside the text, under the head.
 */
@Composable
private fun RecipeLoading(panes: Panes?, photo: Boolean, heroMaxHeight: Dp, onBack: () -> Unit) {
    if (panes != null) {
        val underHead =
            Modifier
                .windowInsetsPadding(WindowInsets.pageTop)
                .padding(top = TopBarHeight + NavigationGap)
        TwoPanes(
            panes,
            start = {
                Column(underHead.padding(horizontal = PageMargin)) {
                    if (photo) {
                        Skeleton(
                            Modifier
                                .padding(bottom = Space.s24)
                                .fillMaxWidth()
                                .aspectRatio(HERO_RATIO),
                            shape = AromaTheme.shapes.box,
                        )
                    }
                    LinesSkeleton()
                }
            },
            end = { TextSkeleton(underHead) },
        )
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (photo) {
                Skeleton(Modifier.photoSize(HERO_RATIO, heroMaxHeight))
                TextSkeleton(
                    Modifier
                        .pageColumn()
                        .padding(top = Space.s24),
                )
            } else {
                PageButtons(onBack)
                TextSkeleton(
                    Modifier
                        .pageColumn()
                        .padding(top = NavigationGap),
                )
            }
        }
    }
}

/** Title, byline, times and the first lines, as the page sets them. */
@Composable
private fun TextSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = PageMargin)) {
        Skeleton(
            Modifier
                .fillMaxWidth(TITLE_SHARE)
                .height(TitleSkeletonHeight),
            shape = AromaTheme.shapes.round,
        )
        SkeletonLine(
            Modifier
                .padding(top = Space.s12)
                .fillMaxWidth(BYLINE_SHARE),
        )
        Skeleton(
            Modifier
                .padding(top = Space.s24)
                .fillMaxWidth()
                .height(FactsSkeletonHeight),
            shape = AromaTheme.shapes.box,
        )
        LinesSkeleton(Modifier.padding(top = Space.s24))
    }
}

@Composable
private fun LinesSkeleton(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.s16)) {
        listOf(1f, 1f, TITLE_SHARE).forEach { width -> SkeletonLine(Modifier.fillMaxWidth(width)) }
    }
}
