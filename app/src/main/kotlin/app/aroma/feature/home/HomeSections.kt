package app.aroma.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.CardCarousel
import app.aroma.ui.components.CompactButtonReach
import app.aroma.ui.components.CookbookCard
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeCard
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.RecipeMetaLine
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.deletedRes
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.rememberTitleLines
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.CardCaptionTop
import app.aroma.ui.theme.EyebrowGap
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

@Composable
internal fun HomePartView(
    part: HomePart,
    state: HomeUiState,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
) {
    when (part) {
        FirstRecipePart -> FirstRecipe(actions, modifier.padding(horizontal = PageMargin))
        is BlockPart -> BlockView(part, state, actions, page, modifier)
    }
}

@Composable
private fun BlockView(
    part: BlockPart,
    state: HomeUiState,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
) {
    val block = part.block
    val title = block.shownTitle(state.sources)
    val boxed = modifier.padding(horizontal = PageMargin)
    when (block.kind) {
        HomeKind.Today -> TodayBox(part, state, actions, boxed)
        HomeKind.Week if block.look == HomeLook.Days -> DaysBox(state, title, actions.onOpenPlan, boxed)
        HomeKind.Week -> WeekBox(state, title, actions.onOpenPlan, boxed)
        HomeKind.Shopping -> ShoppingBox(block, title, state, actions, boxed)
        HomeKind.Pantry -> PantryBox(title, state.pantry, actions.onOpenPantry, boxed)
        HomeKind.Rating -> state.toRate?.let { RatePromptSlot(it, actions, boxed) }
        HomeKind.Cookbooks -> Cookbooks(block, title, state.covers, actions, page, modifier)
        else -> Recipes(part, title, state, actions, page, modifier)
    }
}

@Composable
private fun Recipes(
    part: BlockPart,
    title: String,
    state: HomeUiState,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
) {
    val (block, recipes) = part
    val action =
        when {
            block.kind == HomeKind.Random -> {
                HeaderAction(R.drawable.ic_refresh, stringResource(R.string.home_random_another)) { actions.onAnother(block.id) }
            }

            block.kind == HomeKind.Ideas || state.feeds[block.id].orEmpty().size > recipes.size -> {
                showAll { actions.onShowAll(block, title) }
            }

            else -> {
                null
            }
        }
    Titled(title, page, action, modifier) {
        when {
            recipes.isEmpty() -> {
                NothingChosen(block, state.sources, actions)
            }

            block.look == HomeLook.List -> {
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

            block.look == HomeLook.Large -> {
                LargeRecipe(recipes.first(), actions)
            }

            else -> {
                Cards(recipes, key = { it.id }, name = { it.name }, block.look, page) { recipe, titleLines, card ->
                    RecipeCard(
                        recipe = recipe,
                        onClick = { actions.onOpenRecipe(recipe.id) },
                        onLongClick = { actions.onRecipeMenu(recipe, it) },
                        titleLines = titleLines,
                        modifier = card,
                    )
                }
            }
        }
    }
}

@Composable
private fun Cookbooks(
    block: HomeBlock,
    title: String,
    covers: List<CookbookCover>,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
) {
    Titled(title, page, showAll(actions.onOpenCookbooks), modifier) {
        Cards(covers, key = { it.cookbook.id }, name = { it.cookbook.name }, block.look, page) { cover, titleLines, card ->
            CookbookCard(cover, onClick = { actions.onOpenCookbook(cover.cookbook) }, modifier = card, titleLines = titleLines)
        }
    }
}

@Composable
@ReadOnlyComposable
private fun showAll(onClick: () -> Unit) = HeaderAction(R.drawable.ic_more_horiz, stringResource(R.string.action_show_all), onClick)

@Composable
private fun Titled(
    title: String,
    page: HomePage,
    action: HeaderAction?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SectionTitle(title, Modifier.pageColumn(page.columnWidth), action)
        content()
    }
}

@Composable
private fun <T> Cards(
    items: List<T>,
    key: (T) -> String,
    name: (T) -> String,
    look: HomeLook,
    page: HomePage,
    card: @Composable (item: T, titleLines: Int, modifier: Modifier) -> Unit,
) {
    if (look == HomeLook.Row) {
        val row = rememberLazyListState()
        val first = items.firstOrNull()?.let(key)
        var shownFirst by rememberSaveable { mutableStateOf(first) }
        // Other recipes, such as new picks, are shown from the first one on; coming back to the row does not move it.
        LaunchedEffect(first) {
            if (shownFirst == first) return@LaunchedEffect
            shownFirst = first
            row.animateScrollToItem(0)
        }
        CardCarousel(items, key, name, inset = page.rowInset, state = row, card = card)
    } else {
        val grid = page.grid
        val shown = items.take(GRID_ROWS * grid.columns)
        val titleLines = rememberTitleLines(shown.map(name), grid.cardWidth)
        Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(GridRowGap)) {
            shown.chunked(grid.columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(GridColumnGap)) {
                    row.forEach { card(it, titleLines, Modifier.width(grid.cardWidth)) }
                }
            }
        }
    }
}

@Composable
private fun LargeRecipe(recipe: RecipeSummary, actions: HomeActions) {
    Column(
        Modifier
            .padding(horizontal = PageMargin)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.home_open_recipe)) { actions.onOpenRecipe(recipe.id) },
    ) {
        RecipeImage(
            image = recipe.photo,
            size = PhotoSize.Small,
            shape = AromaTheme.shapes.cardImage,
            modifier = Modifier.fillMaxWidth().aspectRatio(LARGE_PHOTO),
        )
        Column(Modifier.padding(top = CardCaptionTop)) {
            RecipeMetaLine(recipe, Modifier.padding(bottom = EyebrowGap))
            Text(recipe.name, style = AromaTheme.type.feature)
        }
        if (recipe.description.isNotBlank()) {
            Text(
                text = recipe.description,
                style = AromaTheme.type.bodySmall,
                maxLines = 2,
                modifier = Modifier.padding(top = Space.s4),
            )
        }
    }
}

private const val LARGE_PHOTO = 4f / 3f

/** Says how to fill a section that has no recipes yet; only Mealie's own rules fill some cookbooks. */
@Composable
private fun NothingChosen(block: HomeBlock, sources: HomeSources, actions: HomeActions) {
    val cookbook = sources.cookbooks.firstOrNull { it.id == block.source }
    val missing = cookbook?.missing(sources.organizers)
    when {
        block.kind == HomeKind.Saved -> {
            EmptyState(
                stringResource(R.string.home_saved_empty),
                actionLabel = stringResource(R.string.home_to_recipes),
                onAction = actions.onOpenRecipes,
            )
        }

        block.kind == HomeKind.Pinned -> {
            EmptyState(
                stringResource(R.string.home_list_empty),
                actionLabel = stringResource(R.string.cookbook_add_recipes),
                onAction = { actions.onPickRecipes(block) },
            )
        }

        missing != null -> {
            EmptyState(
                stringResource(missing.deletedRes()),
                actionLabel = stringResource(R.string.home_to_cookbook),
                onAction = { actions.onOpenCookbook(cookbook) },
            )
        }

        cookbook?.rule is CookbookRule.Filed -> {
            EmptyState(
                stringResource(R.string.home_cookbook_empty),
                actionLabel = stringResource(R.string.cookbook_add_recipes),
                onAction = { actions.onAddRecipes(cookbook) },
            )
        }

        else -> {
            EmptyState(stringResource(R.string.cookbook_by_rule))
        }
    }
}

@Composable
private fun FirstRecipe(actions: HomeActions, modifier: Modifier = Modifier) {
    TonalBox(modifier) {
        Text(stringResource(R.string.first_recipe_title), style = AromaTheme.type.section, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.home_first_sources),
            style = AromaTheme.type.bodySmall,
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s16)) {
            TextAction(stringResource(R.string.home_first_restore), actions.onRestoreBackup)
            TextAction(stringResource(R.string.home_first_mealie), actions.onConnectMealie)
        }
    }
}
