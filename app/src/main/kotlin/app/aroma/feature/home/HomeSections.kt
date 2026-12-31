package app.aroma.feature.home

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.CookbookCover
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.RecipeSummary
import app.aroma.data.settings.HomeBlock
import app.aroma.data.settings.HomeKind
import app.aroma.data.settings.HomeLook
import app.aroma.ui.components.CardCarousel
import app.aroma.ui.components.CookbookRow
import app.aroma.ui.components.DishFan
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GRID_COLLAGE
import app.aroma.ui.components.Group
import app.aroma.ui.components.HeadPicture
import app.aroma.ui.components.HeaderAction
import app.aroma.ui.components.HoldAction
import app.aroma.ui.components.PictureHead
import app.aroma.ui.components.ROW_COLLAGE
import app.aroma.ui.components.RecipeCard
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.WaysToAdd
import app.aroma.ui.components.besideSign
import app.aroma.ui.components.clickableWithMenu
import app.aroma.ui.components.cookbookPlaces
import app.aroma.ui.components.deletedRes
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressTint
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.rememberTitleLines
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.GridColumnGap
import app.aroma.ui.theme.GridRowGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space

/** Two cards in a row are as high as the higher one. */
@Composable
internal fun HomeRowView(
    row: HomeRow,
    state: HomeUiState,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
    held: (HomePart) -> Modifier = { Modifier },
) {
    val only = row.parts.singleOrNull()
    if (only != null) {
        HomePartView(only, state, actions, page, modifier.then(held(only)))
        return
    }
    Row(
        modifier.padding(horizontal = BarMargin).height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        row.parts.forEach { part ->
            if (part is BlockPart) TileView(part, state, actions, beside = true, Modifier.weight(1f).fillMaxHeight().then(held(part)))
        }
    }
}

@Composable
private fun TileView(
    part: BlockPart,
    state: HomeUiState,
    actions: HomeActions,
    beside: Boolean,
    modifier: Modifier = Modifier,
) {
    val title = part.block.shownTitle(state.sources)
    val held = customize(part.block, actions)
    if (part.block.kind == HomeKind.Pantry) {
        val photos = remember(state) { state.tilePhotos() }
        PantryTile(title, state.pantry, photos, beside, actions.onOpenPantry, held, modifier)
    } else {
        val list = state.listIdOf(part.block) ?: return
        ShoppingTile(title, state.openItems[list] ?: 0, state.items[list].orEmpty(), { actions.onOpenShopping(list) }, held, modifier)
    }
}

@Composable
internal fun HomePartView(
    part: HomePart,
    state: HomeUiState,
    actions: HomeActions,
    page: HomePage,
    modifier: Modifier = Modifier,
) {
    when (part) {
        FirstRecipePart -> FirstRecipe(actions, page, modifier)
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
    when (block.kind) {
        HomeKind.Today -> {
            TodaySection(part, state, actions, modifier)
        }

        HomeKind.Week if block.look == HomeLook.Days -> {
            NextDays(state, title, actions.onOpenPlan, modifier, customize(block, actions))
        }

        HomeKind.Week -> {
            WeekStrip(state, title, actions.onOpenPlan, actions.onAddToPlan, modifier, customize(block, actions))
        }

        HomeKind.Shopping if block.look == HomeLook.Items -> {
            ShoppingList(block, title, state, actions, modifier)
        }

        HomeKind.Shopping, HomeKind.Pantry -> {
            TileView(
                part,
                state,
                actions,
                beside = false,
                modifier.padding(horizontal = BarMargin).fillMaxWidth(),
            )
        }

        HomeKind.Rating -> {
            state.toRate?.let { RatePromptSlot(it, actions, modifier) }
        }

        HomeKind.Cookbooks -> {
            Cookbooks(block, title, state.covers, actions, page, modifier)
        }

        else -> {
            Recipes(part, title, state, actions, page, modifier)
        }
    }
}

@Composable
private fun ShoppingList(
    block: HomeBlock,
    title: String,
    state: HomeUiState,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val list = state.listIdOf(block) ?: return
    ShoppingRows(
        title = title,
        items = state.items[list].orEmpty(),
        onOpen = { actions.onOpenShopping(list) },
        onToggle = { actions.onToggleItem(list, it) },
        modifier = modifier,
        held = customize(block, actions),
    )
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
    // What a section without recipes says has room of its own above it.
    Titled(title, page, action, modifier, if (recipes.isEmpty()) 0.dp else SectionTitleGap, customize(block, actions)) {
        when {
            recipes.isEmpty() -> {
                NothingChosen(block, state.sources, actions)
            }

            block.look == HomeLook.List -> {
                Column(verticalArrangement = Arrangement.spacedBy(Space.s16)) {
                    recipes.forEach { recipe ->
                        RecipeRow(
                            recipe = recipe,
                            onClick = { actions.onOpenRecipe(recipe.id) },
                            onLongClick = { actions.onRecipeMenu(recipe, it) },
                            modifier = Modifier.padding(horizontal = PageMargin),
                        )
                    }
                }
            }

            block.look == HomeLook.Large -> {
                LargeRecipe(recipes.first(), actions)
            }

            else -> {
                Cards(recipes, block.look, page) { recipe, titleLines, card ->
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
    Titled(title, page, showAll(actions.onOpenCookbooks), modifier, held = customize(block, actions)) {
        if (block.look == HomeLook.Row) {
            CookbookRow(cookbookPlaces(covers, ROW_COLLAGE, actions.onOpenCookbook), inset = page.rowInset)
        } else {
            val columns = page.grid.cookbooks
            Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(GridRowGap)) {
                cookbookPlaces(covers.take(GRID_ROWS * columns), GRID_COLLAGE, actions.onOpenCookbook).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(GridColumnGap)) {
                        row.forEach { it.card(Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun showAll(onClick: () -> Unit) = HeaderAction(R.drawable.ic_chevron_right, stringResource(R.string.action_show_all), onClick)

@Composable
@ReadOnlyComposable
private fun customize(block: HomeBlock, actions: HomeActions) =
    HoldAction(stringResource(R.string.home_customize)) { actions.onCustomize(block.id) }

@Composable
private fun Titled(
    title: String,
    page: HomePage,
    action: HeaderAction?,
    modifier: Modifier = Modifier,
    gap: Dp = SectionTitleGap,
    held: HoldAction? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SectionTitle(title, Modifier.pageColumn(page.columnWidth), action, gap, held)
        content()
    }
}

@Composable
private fun Cards(
    recipes: List<RecipeSummary>,
    look: HomeLook,
    page: HomePage,
    card: @Composable (recipe: RecipeSummary, titleLines: Int, modifier: Modifier) -> Unit,
) {
    if (look == HomeLook.Row) {
        val row = rememberLazyListState()
        val first = recipes.firstOrNull()?.id
        var shownFirst by rememberSaveable { mutableStateOf(first) }
        // Other recipes, such as new picks, are shown from the first one on; coming back to the row does not move it.
        LaunchedEffect(first) {
            if (shownFirst == first) return@LaunchedEffect
            shownFirst = first
            row.animateScrollToItem(0)
        }
        CardCarousel(recipes, { it.id }, { it.name }, inset = page.rowInset, state = row, card = card)
    } else {
        val grid = page.grid
        val shown = recipes.take(GRID_ROWS * grid.columns)
        Column(Modifier.fillMaxWidth().padding(horizontal = PageMargin), verticalArrangement = Arrangement.spacedBy(GridRowGap)) {
            shown.chunked(grid.columns).forEach { row ->
                val titleLines = rememberTitleLines(row.map { it.name }, grid.cardWidth)
                Row(horizontalArrangement = Arrangement.spacedBy(GridColumnGap)) {
                    row.forEach { card(it, titleLines, Modifier.width(grid.cardWidth)) }
                }
            }
        }
    }
}

/** One dish on a large photo, with its name on it. */
@Composable
private fun LargeRecipe(recipe: RecipeSummary, actions: HomeActions) {
    val interaction = remember { MutableInteractionSource() }
    val menu = { place: IntRect? -> actions.onRecipeMenu(recipe, place) }
    PictureHead(
        pictured = true,
        height = headHeight(LARGE_SHARE).coerceIn(LeastLarge, MostLarge),
        top = CardPadding,
        bottom = CardPadding,
        modifier =
            Modifier
                .padding(horizontal = BarMargin)
                .clickableWithMenu(
                    interaction = interaction,
                    onClick = { actions.onOpenRecipe(recipe.id) },
                    onLongClick = menu,
                    scales = true,
                    onClickLabel = stringResource(R.string.home_open_recipe),
                ).pressTint(interaction, AromaTheme.shapes.large),
        card = true,
        picture = { HeadPicture(recipe.photo, recipe.name, pictured = true, Modifier.matchParentSize()) },
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding)) {
            recipeTime(recipe)?.let { Text(it, AromaTheme.type.eyebrow) }
            Text(recipe.name, AromaTheme.type.feature, Modifier.padding(top = 2.dp), color = AromaTheme.colors.ink)
        }
    }
}

private const val LARGE_SHARE = 0.36f
private val LeastLarge = 200.dp
private val MostLarge = 380.dp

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
                onAction = { actions.onOpenCookbook(CookbookCover(cookbook, recipeCount = 0, photos = emptyList())) },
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

/** Below it stands what someone does who has recipes already. */
@Composable
private fun FirstRecipe(actions: HomeActions, page: HomePage, modifier: Modifier = Modifier) {
    Column(modifier.pageColumn(page.columnWidth), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyPage(
            title = stringResource(R.string.first_recipe_title),
            text = stringResource(R.string.home_first_sources),
            picture = { DishFan(signs = WaysToAdd) },
            actionLabel = stringResource(R.string.recipes_add),
            actionIcon = R.drawable.ic_add,
            onAction = actions.onAddRecipe,
        )
        Column(Modifier.pageColumn().padding(top = Space.s40)) {
            Group(stringResource(R.string.home_first_returning)) {
                SettingsRow(stringResource(R.string.home_first_restore), icon = R.drawable.ic_archive, onClick = actions.onRestoreBackup)
                Separator(start = besideSign)
                SettingsRow(stringResource(R.string.home_first_mealie), icon = R.drawable.ic_sync, onClick = actions.onConnectMealie)
            }
        }
    }
}
