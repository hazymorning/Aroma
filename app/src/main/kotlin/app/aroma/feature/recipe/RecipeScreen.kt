package app.aroma.feature.recipe

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.ShownStep
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSetup
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.feature.editor.ReworkJob
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.StatusBarOverPhoto
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import java.time.LocalDate

/**
 * Of the ingredients, those [atHand] need not be bought. For a rework, [translate] is what was chosen last time and
 * [sendsTo] the AI that the cook has not been told about yet.
 */
data class RecipeUiState(
    val id: String = "",
    val recipe: Recipe? = null,
    val steps: List<ShownStep> = emptyList(),
    val scale: Double = 1.0,
    val measures: MeasureSystem = MeasureSystem.AsWritten,
    val ingredientsInSteps: IngredientsInSteps = IngredientsInSteps.Used,
    val checkedIngredients: Set<Int> = emptySet(),
    val atHand: Set<Int> = emptySet(),
    val today: LocalDate = LocalDate.now(),
    val error: AromaError? = null,
    val confirmed: QuickAction? = null,
    val aiAvailable: Boolean = false,
    val sendsTo: AiSetup? = null,
    val translate: Boolean = false,
    val rework: ReworkJob? = null,
) {
    val isLoading: Boolean get() = recipe == null && error == null

    val isFavorite: Boolean get() = recipe?.isFavorite == true

    /** One rework at a time, and the next only once the page has shown how the last one ended. */
    val canRework: Boolean get() = aiAvailable && rework == null
}

/** What was just done shows as a check on its button for a moment. */
enum class QuickAction { Plan, Shop }

data class RecipeActions(
    val onBack: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onScaleChange: (Double) -> Unit = {},
    val onToggleIngredient: (Int) -> Unit = {},
    val onStartCooking: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
    val onOpen: (RecipeMenuSheet) -> Unit = {},
)

private const val HERO_KEY = "hero"
internal const val TITLE_KEY = "title"
internal const val INGREDIENTS_KEY = "ingredients"

/** What is being read stays in view when the window changes between one column and two panes. */
@Composable
internal fun RecipeScreen(state: RecipeUiState, actions: RecipeActions, onTop: Boolean = true) {
    val window = LocalWindowLayout.current
    val recipe = state.recipe
    val twoPanes = window.twoPanes && recipe?.ingredients?.isEmpty() != true
    val photoAcross = !twoPanes && !window.shortHeight
    val hero = photoAcross && recipe?.photo != null
    val reading = rememberLazyListState()
    val ingredients = rememberLazyListState()
    val density = LocalDensity.current
    val barBottom = WindowInsets.pageTop.getTop(density) + with(density) { TopBarHeight.roundToPx() }
    val leadKey = if (hero) HERO_KEY else TITLE_KEY
    val scrolledAway by remember(reading, barBottom, leadKey) {
        derivedStateOf { reading.bottomOf(leadKey)?.let { it <= barBottom } ?: (reading.firstVisibleItemIndex > 0) }
    }
    val overPhoto = if (recipe != null) hero && !scrolledAway else state.isLoading && photoAcross
    val rows = rememberIngredientRows(recipe, state.scale, state.measures)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = if (twoPanes) Panes.of(maxWidth) else null
        Crossfade(state.page, animationSpec = Motion.state(), label = "recipePage") { page ->
            when (page) {
                RecipePage.Outline -> {
                    RecipeLoading(panes, actions.onBack)
                }

                RecipePage.Error -> {
                    val belowBar = Modifier.windowInsetsPadding(WindowInsets.pageTop).padding(top = TopBarHeight + HeaderTop)
                    state.error?.let { ErrorState(it, belowBar) }
                }

                RecipePage.Recipe -> {
                    if (recipe != null && panes != null) {
                        RecipePanes(panes, recipe, state, actions, rows, ingredients, reading)
                    } else if (recipe != null) {
                        RecipeColumn(recipe, state, actions, rows, hero, reading)
                    }
                }
            }
        }
        if (panes != null) {
            HeadBar(
                state,
                actions,
                raised = ingredients.canScrollBackward || reading.canScrollBackward,
                columnWidth = panes.total,
                titleShown = recipe != null && scrolledAway,
            )
        } else {
            RecipeHead(
                state,
                actions,
                collapsed = if (recipe != null) scrolledAway else !state.isLoading,
                overPhoto = overPhoto,
                scrolled = reading::scrolledBeneath,
            )
        }
        if (recipe != null) RecipeActionBar(recipe, state.confirmed, actions, Modifier.align(Alignment.BottomCenter))
    }
    StatusBarOverPhoto(overPhoto && onTop)
}

private enum class RecipePage { Outline, Recipe, Error }

private val RecipeUiState.page: RecipePage
    get() =
        when {
            recipe != null -> RecipePage.Recipe
            error != null -> RecipePage.Error
            else -> RecipePage.Outline
        }

@Composable
private fun RecipeColumn(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    hero: Boolean,
    reading: LazyListState,
) {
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
                    onUnsave = actions.onToggleFavorite,
                    scrolled = { if (reading.firstVisibleItemIndex == 0) reading.firstVisibleItemScrollOffset else 0 },
                )
            } else {
                PageButtons(actions.onBack, IconButtonPlace.Header) {
                    SaveButton(state.isFavorite, actions.onToggleFavorite, IconButtonPlace.Header)
                    MoreMenu(state, actions, IconButtonPlace.Header)
                }
            }
        }
        recipeBody(recipe, state, actions, rows, titleTop = if (hero) Space.s24 else NavigationGap, withIngredients = true)
    }
}

@Composable
private fun RecipePanes(
    panes: Panes,
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    ingredients: LazyListState,
    reading: LazyListState,
) {
    TwoPanes(
        panes,
        start = { IngredientsPane(recipe, state, actions, rows, ingredients) },
        end = {
            LazyColumn(
                state = reading,
                contentPadding = PaddingValues(bottom = actionBarInset() + EndSpace),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = HERO_KEY) { Spacer(Modifier.windowInsetsPadding(WindowInsets.pageTop).height(TopBarHeight)) }
                recipeBody(recipe, state, actions, rows, titleTop = NavigationGap, withIngredients = false)
            }
        },
    )
}

@Composable
private fun IngredientsPane(
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    list: LazyListState,
) {
    val photo = recipe.photo.takeUnless { LocalWindowLayout.current.shortHeight }
    val head = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = head, bottom = navigation + EndSpace),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (photo != null) {
            item(key = "photo") {
                RecipeImage(
                    image = photo,
                    size = PhotoSize.Full,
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
                rows,
                Modifier.padding(start = PageMargin, end = PageMargin, top = if (photo != null) Space.s24 else NavigationGap),
            )
        }
    }
}

private fun LazyListState.bottomOf(key: Any): Int? = layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.let { it.offset + it.size }

@Composable
private fun RecipeActionBar(recipe: Recipe, confirmed: QuickAction?, actions: RecipeActions, modifier: Modifier = Modifier) {
    BottomActionBar(
        primary = { width ->
            PrimaryButton(
                text = stringResource(R.string.recipe_start_cooking),
                onClick = actions.onStartCooking,
                icon = R.drawable.ic_cooking,
                enabled = recipe.steps.isNotEmpty(),
                modifier = width,
            )
        },
        modifier = modifier,
        leading = {
            IconButton(
                icon = R.drawable.ic_calendar_add,
                contentDescription = stringResource(R.string.recipe_action_plan),
                onClick = { actions.onOpen(RecipeMenuSheet.Plan) },
                place = IconButtonPlace.Bar,
                confirmed = confirmed == QuickAction.Plan,
            )
            if (recipe.ingredients.isNotEmpty()) {
                IconButton(
                    icon = R.drawable.ic_basket,
                    contentDescription = stringResource(R.string.recipe_action_shop),
                    onClick = { actions.onOpen(RecipeMenuSheet.Shop) },
                    place = IconButtonPlace.Bar,
                    confirmed = confirmed == QuickAction.Shop,
                )
            }
        },
    )
}
