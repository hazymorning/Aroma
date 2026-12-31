package app.aroma.feature.recipe

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.aroma.core.format.MeasureSystem
import app.aroma.core.format.ShownStep
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.data.AromaError
import app.aroma.data.ai.AiSetup
import app.aroma.data.settings.IngredientsInSteps
import app.aroma.feature.editor.ReworkJob
import app.aroma.ui.components.DishImage
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.HeadFade
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IngredientRow
import app.aroma.ui.components.LocalPageComes
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PhotoLeaves
import app.aroma.ui.components.SignsOverPhoto
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.bottomOf
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.goneAtHead
import app.aroma.ui.components.headBelow
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.headOf
import app.aroma.ui.components.isAbove
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.rememberIngredientRows
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.topBarInset
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.DishTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderTop
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import java.time.LocalDate

/**
 * Of the ingredients, those [atHand] need not be bought. [planned] is the next day the recipe is planned for, and [toBuy]
 * is true while something for it is open on a shopping list. It is in Mealie as well if it [isSynced]. For a rework,
 * [translate] is what was chosen last time and [sendsTo] the AI that the cook has not been told about yet.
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
    val planned: LocalDate? = null,
    val toBuy: Boolean = false,
    val isCooking: Boolean = false,
    val timesCooked: Int = 0,
    val isSynced: Boolean = false,
    val error: AromaError? = null,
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
    val reading = rememberLazyListState()
    val ingredients = rememberLazyListState()
    val header = rememberHeaderState(reading)
    val bar = topBarInset()
    val hero = !window.actionsInHead && !window.shortHeight
    val scrolledAway = if (hero) reading.isAbove(bar + PhotoLeaves, HERO_KEY) else reading.isAbove(bar + HeadFade / 2, TITLE_KEY)
    val rows = rememberIngredientRows(recipe, state.scale, state.measures)
    DishTheme(recipe?.photo) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val panes = if (twoPanes) Panes.of(maxWidth) else null
            val column = minOf(maxWidth, panes?.total ?: ReadingWidth)
            val overPhoto = recipe?.photo != null && hero && !scrolledAway
            SignsOverPhoto(shown = overPhoto && onTop)
            GlassPage(
                bars = {
                    RecipeTopBar(
                        state,
                        actions,
                        titleShown = if (hero) header.collapsed else header.titleGone || scrolledAway,
                        column = column,
                        cooks = window.actionsInHead,
                    )
                    if (!window.actionsInHead && recipe != null) {
                        RecipeActionBar(recipe, state, actions, Modifier.align(Alignment.BottomCenter))
                    }
                },
                foot = if (window.actionsInHead) navigationInset() else actionBarInset(),
                head = {
                    when {
                        // Each of two columns fades out for itself, and what is still loading stays where it is.
                        panes != null || state.page != RecipePage.Recipe -> 0f

                        hero -> headBelow(reading.bottomOf(HERO_KEY), bar)

                        else -> headOf(reading.scrolledBeneath())
                    }
                },
                overPhoto = overPhoto,
            ) {
                val change: FiniteAnimationSpec<Float> = if (LocalPageComes.current) snap() else Motion.state()
                Crossfade(state.page, animationSpec = change, label = "recipePage") { page ->
                    when (page) {
                        RecipePage.Outline -> {
                            RecipeLoading(panes, hero)
                        }

                        RecipePage.Error -> {
                            state.error?.let { ErrorState(it, Modifier.padding(top = topBarInset() + HeaderTop)) }
                        }

                        RecipePage.Recipe -> {
                            if (recipe != null && panes != null) {
                                RecipePanes(panes, recipe, state, actions, rows, header, ingredients, reading)
                            } else if (recipe != null) {
                                RecipeColumn(recipe, state, actions, rows, header, hero, reading)
                            }
                        }
                    }
                }
            }
        }
    }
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
    header: HeaderState,
    hero: Boolean,
    reading: LazyListState,
) {
    val bar = if (LocalWindowLayout.current.actionsInHead) navigationInset() else actionBarInset()
    val column = Modifier.pageColumn().clearOfBars(foot = bar)
    LazyColumn(
        state = reading,
        contentPadding = PaddingValues(bottom = bar + EndSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = HERO_KEY) {
            if (hero) {
                Hero(recipe, header) { if (reading.firstVisibleItemIndex == 0) reading.firstVisibleItemScrollOffset.toFloat() else 0f }
            } else {
                HeadRoom()
            }
        }
        recipeBody(recipe, state, actions, rows, column, header.takeUnless { hero }, withIngredients = true)
    }
}

@Composable
private fun RecipePanes(
    panes: Panes,
    recipe: Recipe,
    state: RecipeUiState,
    actions: RecipeActions,
    rows: List<IngredientRow>,
    header: HeaderState,
    ingredients: LazyListState,
    reading: LazyListState,
) {
    val column = Modifier.pageColumn(panes.end).clearOfBars(foot = navigationInset())
    TwoPanes(
        panes,
        start = { IngredientsPane(recipe, state, actions, rows, ingredients) },
        end = {
            LazyColumn(
                state = reading,
                contentPadding = PaddingValues(bottom = navigationInset() + EndSpace),
                modifier = Modifier.fillMaxSize().goneAtHead(reading::scrolledBeneath),
            ) {
                item(key = "head") { HeadRoom() }
                recipeBody(recipe, state, actions, rows, column, header, withIngredients = false)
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
    val pictured = !LocalWindowLayout.current.shortHeight && recipe.photo != null
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = navigationInset() + EndSpace),
        modifier = Modifier.fillMaxSize().goneAtHead(list::scrolledBeneath),
    ) {
        item(key = HERO_KEY) {
            Column {
                HeadRoom()
                if (pictured) PictureInPane(recipe)
            }
        }
        item(key = INGREDIENTS_KEY) {
            val top = Modifier.clearOfBars(foot = navigationInset()).padding(top = if (pictured) Space.s32 else Space.s16)
            Ingredients(recipe, state, actions, rows, top)
        }
    }
}

/** What the buttons over the page cover. */
@Composable
private fun HeadRoom() = Spacer(Modifier.height(topBarInset()))

@Composable
private fun PictureInPane(recipe: Recipe) {
    val place = Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = Space.s16)
    DishImage(recipe.photo, recipe.name, PhotoSize.Full, place.photoSize(PANE_PHOTO, headHeight(PANE_SHARE)), AromaTheme.shapes.large)
}

private const val PANE_PHOTO = 1f
internal const val PANE_SHARE = 0.5f
