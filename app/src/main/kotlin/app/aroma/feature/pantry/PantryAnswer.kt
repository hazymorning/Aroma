package app.aroma.feature.pantry

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.PantryMatch
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.ChoiceRow
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.HeadPicture
import app.aroma.ui.components.HeadSide
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PictureHead
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.clearOfBars
import app.aroma.ui.components.clickableWithMenu
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pressTint
import app.aroma.ui.components.recipeTime
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.spokenList
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.BarMargin
import app.aroma.ui.theme.CardPadding
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget

/**
 * What can be cooked, the recipes that need the least first. They glide to a new place only when the answer changes, not
 * while the shelf above them opens or closes. In a window with two [panes] the shelf stands beside them, and the
 * [firstLine] on the line of what is there.
 */
internal fun LazyListScope.answer(
    state: PantryUiState,
    actions: PantryActions,
    glides: Boolean,
    panes: Panes? = null,
    firstLine: Modifier = Modifier.padding(top = HeaderGap),
) {
    val column = panes?.end ?: ReadingWidth
    if (state.severalMeals) {
        item(key = "meals") {
            val top = if (panes == null) Space.s16 else 0.dp
            Meals(state, actions, panes, Modifier.animateOpenRow(this, glides).clearOfBars(foot = navigationInset()).padding(top = top))
        }
    }
    if (state.isReading) {
        item(key = "reading") {
            Text(
                text = readingLine(state),
                style = AromaTheme.type.meta,
                modifier =
                    Modifier
                        .animateOpenRow(this, glides)
                        .pageColumn(column)
                        .then(if (state.severalMeals) Modifier.padding(top = Space.s16) else firstLine)
                        .padding(horizontal = PageMargin),
            )
        }
    }
    if (state.matches.isEmpty()) loading(column)
    state.matches.groupBy { minOf(it.missing.size, A_FEW + 1) }.entries.forEachIndexed { group, (missing, matches) ->
        item(key = "group-$missing") {
            val place =
                when {
                    group > 0 -> Modifier.padding(top = SectionGap)
                    state.severalMeals || state.isReading -> Modifier.padding(top = HeaderGap)
                    else -> firstLine
                }
            SectionTitle(groupTitle(missing), Modifier.animateOpenRow(this, glides).pageColumn(column).then(place))
        }
        itemsIndexed(matches, key = { _, match -> "recipe-${match.recipe.id}" }) { index, match ->
            val listed = match.recipe.id in state.onList
            Column(Modifier.animateOpenRow(this, glides).clearOfBars(foot = navigationInset()).pageColumn(column)) {
                if (index > 0) Spacer(Modifier.height(Space.s16))
                if (group == 0 && index == 0) FirstMatch(match, listed, actions) else MatchRow(match, listed, actions)
            }
        }
    }
}

@Composable
@ReadOnlyComposable
private fun groupTitle(missing: Int): String =
    when {
        missing == 0 -> stringResource(R.string.pantry_ready)
        missing <= A_FEW -> pluralStringResource(R.plurals.pantry_missing, missing, missing)
        else -> stringResource(R.string.pantry_missing_more, A_FEW)
    }

/** Recipes that lack more stand together in one last group. */
private const val A_FEW = 3

/** They keep to one line, except on a large screen, which has room to show all of them. */
@Composable
private fun Meals(state: PantryUiState, actions: PantryActions, panes: Panes?, modifier: Modifier = Modifier) {
    val choices = listOf(null) + state.meals
    val options = choices.map { meal -> if (meal == null) stringResource(R.string.recipes_all_kinds) else mealLabel(meal) }
    val chosen = choices.indexOf(state.meal)
    val onSelect = { index: Int -> actions.onChooseMeal(choices[index]) }
    if (panes != null && !LocalWindowLayout.current.shortHeight) {
        ChoicePills(options, chosen, onSelect, modifier.pageColumn(panes.end))
    } else {
        ChoiceRow(options, chosen, onSelect, modifier, startFades = panes != null)
    }
}

/** The best answer stands first, with its name on a large photo. */
@Composable
private fun FirstMatch(match: PantryMatch, listed: Boolean, actions: PantryActions) {
    val recipe = match.recipe
    val interaction = remember { MutableInteractionSource() }
    val most = LocalWindowInfo.current.containerDpSize.height * LARGEST_SHARE
    Column(Modifier.padding(horizontal = BarMargin)) {
        PictureHead(
            pictured = true,
            height = minOf(LargePhoto, most),
            top = CardPadding,
            bottom = CardPadding,
            modifier =
                Modifier
                    .clickableWithMenu(
                        interaction = interaction,
                        onClick = { actions.onOpenRecipe(recipe) },
                        onLongClick = { bounds -> actions.onRecipeMenu(recipe, bounds) },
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
        if (match.missing.isNotEmpty()) {
            Row(
                Modifier.padding(start = PageMargin - BarMargin, top = Space.s8, end = HeadSide - BarMargin),
                horizontalArrangement = Arrangement.spacedBy(Space.s16),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(needsLine(match, listed), AromaTheme.type.bodySmall, Modifier.weight(1f))
                Basket(match, listed, actions)
            }
        }
    }
}

private val LargePhoto = 226.dp

/** In a low window the picture leaves room for what stands below it. */
private const val LARGEST_SHARE = 0.4f

@Composable
private fun MatchRow(match: PantryMatch, listed: Boolean, actions: PantryActions) {
    val recipe = match.recipe
    val onOpen = { actions.onOpenRecipe(recipe) }
    val onMenu = { bounds: IntRect? -> actions.onRecipeMenu(recipe, bounds) }
    if (match.missing.isEmpty()) {
        RecipeRow(recipe, onOpen, Modifier.padding(horizontal = PageMargin), onLongClick = onMenu)
    } else {
        RecipeRow(
            title = recipe.name,
            onClick = onOpen,
            onLongClick = onMenu,
            meta = listOf(needsLine(match, listed)),
            modifier = Modifier.padding(start = PageMargin, end = HeadSide),
            titleLines = TITLE_LINES,
            metaLines = Int.MAX_VALUE,
            trailing = { Basket(match, listed, actions) },
        ) { DishThumbnail(recipe.photo, recipe.name, it) }
    }
}

/** A long name needs them, since the basket takes room from it. */
private const val TITLE_LINES = 5

@Composable
@ReadOnlyComposable
private fun needsLine(match: PantryMatch, listed: Boolean): String =
    stringResource(if (listed) R.string.pantry_listed else R.string.pantry_needs, foodList(match.missing, most = 4))

/** Puts what is missing on the shopping list. Once it is there, a tick takes its place. */
@Composable
private fun Basket(match: PantryMatch, listed: Boolean, actions: PantryActions, modifier: Modifier = Modifier) {
    Crossfade(listed, modifier, animationSpec = Motion.state(), label = "basket") { done ->
        if (done) {
            Box(
                Modifier.size(TouchTarget),
                contentAlignment = Alignment.Center,
            ) { DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.accent) }
        } else {
            IconButton(
                icon = R.drawable.ic_basket_add,
                contentDescription = stringResource(R.string.pantry_buy, spokenList(match.missing)),
                onClick = { actions.onBuy(match.recipe) },
                place = IconButtonPlace.Header,
            )
        }
    }
}

private fun LazyListScope.loading(column: Dp) {
    items(LOADING_ROWS) { index ->
        SkeletonRow(
            Modifier
                .skeletonRow(this)
                .pageColumn(column)
                .padding(start = PageMargin, end = PageMargin, top = if (index == 0) HeaderGap else Space.s12),
        )
    }
}

private const val LOADING_ROWS = 3
