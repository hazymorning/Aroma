package app.aroma.feature.recipe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.Quantities
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Recipe
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.BalancedText
import app.aroma.ui.components.HERO_LINES
import app.aroma.ui.components.HeadCircleIn
import app.aroma.ui.components.HeadGap
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.PhotoHead
import app.aroma.ui.components.RatingStar
import app.aroma.ui.components.Text
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.collapsesInto
import app.aroma.ui.components.headHeight
import app.aroma.ui.components.heroSizes
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.ratingDescription
import app.aroma.ui.components.topBarInset
import app.aroma.ui.components.wholeWordStyle
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale

/** The buttons over the page. Where it has no bar at the bottom, everything it [cooks] and plans with stands here, too. */
@Composable
internal fun RecipeTopBar(
    state: RecipeUiState,
    actions: RecipeActions,
    titleShown: Boolean,
    column: Dp = ReadingWidth,
    cooks: Boolean = false,
) {
    val recipe = state.recipe
    TopBar(
        title = recipe?.name.orEmpty(),
        titleShown = titleShown && recipe != null && (!cooks || column >= TitleFrom),
        columnWidth = column,
        onBack = actions.onBack,
    ) {
        if (recipe != null) {
            if (cooks) HeadActions(recipe, state, actions)
            Row {
                // The name of the dish needs its room, all of it for as long as it shows, or its lines would break anew meanwhile.
                AnimatedVisibility(
                    visible = cooks || !titleShown,
                    enter = fadeIn(Motion.after()) + expandHorizontally(snap(Motion.EDGE), clip = false),
                    exit = fadeOut(Motion.edge()) + shrinkHorizontally(snap(), clip = false),
                ) { Box(Modifier.padding(end = HeadGap)) { SaveButton(state.isFavorite, actions.onToggleFavorite) } }
                MoreMenu(state, actions)
            }
            if (cooks) {
                CookButton(
                    recipe,
                    state.isCooking,
                    actions.onStartCooking,
                    Modifier.padding(start = Space.s4, end = HeadCircleIn),
                    compact = true,
                )
            }
        }
    }
}

/** From here on the head row has room for the name of the dish between the buttons. */
private val TitleFrom = 760.dp

@Composable
private fun SaveButton(saved: Boolean, onToggle: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    IconButton(
        icon = if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
        contentDescription = stringResource(if (saved) R.string.action_unfavorite else R.string.action_favorite),
        onClick = {
            if (!saved) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onToggle()
        },
        place = IconButtonPlace.Header,
    )
}

@Composable
private fun MoreMenu(state: RecipeUiState, actions: RecipeActions) {
    var open by remember { mutableStateOf(false) }
    val measures = state.recipe?.ingredients?.isNotEmpty() == true
    Box {
        IconButton(R.drawable.ic_more_horiz, stringResource(R.string.action_more), { open = true }, place = IconButtonPlace.Header)
        AromaDropdownMenu(
            expanded = open,
            onDismiss = { open = false },
            actions =
                listOfNotNull(
                    actions.entry(R.drawable.ic_star, R.string.recipe_rate, RecipeMenuSheet.Rating),
                    actions.entry(R.drawable.ic_book_add, R.string.recipe_add_to_cookbook, RecipeMenuSheet.Cookbooks),
                    actions.entry(R.drawable.ic_pin, R.string.recipe_pin, RecipeMenuSheet.Pins),
                    actions.entry(R.drawable.ic_tag, R.string.organizers_title, RecipeMenuSheet.Organizers),
                    ItemAction(R.drawable.ic_edit, stringResource(R.string.action_edit), startsGroup = true, onClick = actions.onEdit),
                    if (measures) actions.entry(R.drawable.ic_measure, R.string.measures_title, RecipeMenuSheet.Measures) else null,
                    if (state.canRework) actions.entry(R.drawable.ic_whisk, R.string.recipe_rework, RecipeMenuSheet.Rework) else null,
                    ItemAction(R.drawable.ic_share, stringResource(R.string.action_share), onClick = actions.onShare),
                    actions.entry(R.drawable.ic_delete, R.string.action_delete, RecipeMenuSheet.Delete, destructive = true),
                ),
            signIn = HeadCircleIn,
        )
    }
}

/** The dish from edge to edge with its name on it. */
@Composable
internal fun Hero(recipe: Recipe, header: HeaderState, scrolled: () -> Float) {
    val foot = if (recipe.photo != null && !AromaTheme.colors.isDark) Space.s20 else 0.dp
    PhotoHead(
        photo = recipe.photo,
        name = recipe.name,
        height = heroHeight(recipe.photo != null),
        top = topBarInset() + Space.s32,
        bottom = foot,
        scrolled = scrolled,
    ) { NameAndMeta(recipe, header, Modifier.pageColumn().padding(horizontal = PageMargin)) }
}

/** A photo takes about half of a phone. A dish without one begins with its name. */
@Composable
@ReadOnlyComposable
internal fun heroHeight(photo: Boolean): Dp = if (photo) headHeight(HERO_SHARE) else 0.dp

private const val HERO_SHARE = 0.535f

/** The name, and below it how good the dish is, what it is filed under and where it came from. */
@Composable
internal fun NameAndMeta(recipe: Recipe, header: HeaderState, modifier: Modifier = Modifier) {
    Column(modifier) {
        BoxWithConstraints(Modifier.collapsesInto(header)) {
            val style = wholeWordStyle(recipe.name, maxWidth, heroSizes(), HERO_LINES)
            BalancedText(recipe.name, style, Modifier.semantics { heading() })
        }
        val source = remember(recipe.sourceUrl) { recipe.sourceUrl?.let(::sourceHost) }
        val words = remember(recipe.organizers, source) { (recipe.categories + recipe.tags).map { it.name } + listOfNotNull(source) }
        val rating = recipe.rating
        if (words.isEmpty() && rating == null) return
        Row(Modifier.padding(top = Space.s8)) {
            if (rating != null) Rated(rating, Modifier.padding(end = Space.s12))
            if (words.isNotEmpty()) Text(words.joinToString(SEPARATOR), AromaTheme.type.subtitle, maxLines = 2)
        }
    }
}

@Composable
private fun Rated(rating: Double, modifier: Modifier = Modifier) {
    val colors = AromaTheme.colors
    val description = ratingDescription(rating)
    val figure = Quantities.display(rating, preferFraction = false, locale = currentLocale()).orEmpty()
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(Space.s4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RatingStar(size = RatedStar)
        Text(figure, AromaTheme.type.subtitle.copy(fontWeight = FontWeight.SemiBold), color = colors.ink)
    }
}

private val RatedStar = 15.dp
