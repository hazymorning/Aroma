package app.aroma.feature.recipe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.PhotoSize
import app.aroma.core.model.Recipe
import app.aroma.ui.components.AromaDropdownMenu
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.IconButtonReach
import app.aroma.ui.components.ItemAction
import app.aroma.ui.components.RecipeImage
import app.aroma.ui.components.Ribbon
import app.aroma.ui.components.RibbonSize
import app.aroma.ui.components.StatusBarEdge
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.photoSize
import app.aroma.ui.components.reducedMotion
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.TouchTarget

@Composable
internal fun RecipeHead(
    state: RecipeUiState,
    actions: RecipeActions,
    collapsed: Boolean,
    overPhoto: Boolean,
    scrolled: () -> Float,
) {
    if (!collapsed && !overPhoto) StatusBarEdge(scrolled)
    AnimatedVisibility(visible = collapsed, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        HeadBar(state, actions)
    }
    AnimatedVisibility(visible = overPhoto && !collapsed, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
        PageButtons(actions.onBack, IconButtonPlace.Photo) {
            if (state.recipe != null) {
                AnimatedVisibility(visible = !state.isFavorite, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
                    SaveButton(saved = false, onToggle = actions.onToggleFavorite, place = IconButtonPlace.Photo)
                }
                MoreMenu(state, actions, IconButtonPlace.Photo)
            }
        }
    }
}

@Composable
internal fun HeadBar(
    state: RecipeUiState,
    actions: RecipeActions,
    raised: Boolean = true,
    columnWidth: Dp = ReadingWidth,
    titleShown: Boolean = true,
) {
    TopBar(
        title = state.recipe?.name.orEmpty(),
        collapsed = true,
        raised = raised,
        columnWidth = columnWidth,
        titleShown = titleShown,
        navigation = { BackButton(actions.onBack) },
    ) {
        if (state.recipe != null) {
            SaveButton(state.isFavorite, actions.onToggleFavorite, IconButtonPlace.Header)
            MoreMenu(state, actions, IconButtonPlace.Header)
        }
    }
}

@Composable
internal fun PageButtons(onBack: () -> Unit, place: IconButtonPlace, trailing: @Composable RowScope.() -> Unit = {}) {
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
        IconButton(R.drawable.ic_arrow_back, stringResource(R.string.action_back), onBack, place = place)
        Spacer(Modifier.weight(1f))
        trailing()
    }
}

@Composable
internal fun SaveButton(saved: Boolean, onToggle: () -> Unit, place: IconButtonPlace) {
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

@Composable
internal fun MoreMenu(state: RecipeUiState, actions: RecipeActions, place: IconButtonPlace) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(R.drawable.ic_more_horiz, stringResource(R.string.action_more), onClick = { open = true }, place = place)
        AromaDropdownMenu(
            expanded = open,
            onDismiss = { open = false },
            actions =
                listOfNotNull(
                    ItemAction(R.drawable.ic_edit, stringResource(R.string.action_edit), onClick = actions.onEdit),
                    actions.entry(R.drawable.ic_tag, R.string.organizers_title, RecipeMenuSheet.Organizers),
                    actions.entry(R.drawable.ic_pin, R.string.recipe_pin, RecipeMenuSheet.Pins),
                    actions.entry(R.drawable.ic_book_add, R.string.recipe_add_to_cookbook, RecipeMenuSheet.Cookbooks),
                    actions.entry(R.drawable.ic_star, R.string.recipe_rate, RecipeMenuSheet.Rating),
                    if (state.canRework) actions.entry(R.drawable.ic_sparkle, R.string.recipe_rework, RecipeMenuSheet.Rework) else null,
                    ItemAction(R.drawable.ic_share, stringResource(R.string.action_share), onClick = actions.onShare),
                    actions.entry(R.drawable.ic_delete, R.string.action_delete, RecipeMenuSheet.Delete, destructive = true),
                ),
        )
    }
}

@Composable
internal fun Hero(recipe: Recipe, onUnsave: () -> Unit, scrolled: () -> Int) {
    val statusBar = with(LocalDensity.current) { WindowInsets.pageTop.getTop(this).toDp() }
    val parallax = if (reducedMotion()) 0f else Motion.PARALLAX
    Box(Modifier.photoSize(HERO_RATIO, heroMaxHeight()).clipToBounds()) {
        RecipeImage(
            image = recipe.photo,
            size = PhotoSize.Full,
            fallbackIconSize = HeroPlateSize,
            modifier = Modifier.fillMaxSize().graphicsLayer { translationY = scrolled() * parallax },
        )
        val scrim = AromaTheme.colors.scrim
        Box(
            Modifier
                .fillMaxWidth()
                .height(PhotoShadeHeight)
                .background(Brush.verticalGradient(listOf(scrim.copy(alpha = PHOTO_SHADE), Color.Transparent))),
        )
        Box(Modifier.fillMaxWidth().wrapContentWidth().pageColumn()) {
            Ribbon(
                saved = recipe.isFavorite,
                size = RibbonSize.Hero,
                hang = statusBar,
                onClick = onUnsave,
                onClickLabel = stringResource(R.string.action_unfavorite),
                modifier = Modifier.align(Alignment.TopEnd).padding(end = RibbonEnd),
            )
        }
    }
}

internal const val HERO_RATIO = 4f / 3f
internal val HeroPlateSize = 48.dp

private const val HERO_MAX_SHARE = 0.6f

@Composable
@ReadOnlyComposable
internal fun heroMaxHeight(): Dp = LocalWindowInfo.current.containerDpSize.height * HERO_MAX_SHARE

private val PhotoShadeHeight = 120.dp
private const val PHOTO_SHADE = 0.45f

private val RibbonEnd = PageMargin - IconButtonReach + TouchTarget + (TouchTarget - RibbonSize.Hero.size.width) / 2
