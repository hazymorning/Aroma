package app.aroma.feature.pantry

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateBounds
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.Fit
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Staple
import app.aroma.ui.components.AddField
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PillHeight
import app.aroma.ui.components.Pills
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.ResetAction
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SelectionRow
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.spokenList
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.NavigationGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.ReadingWidth
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.TouchTarget
import app.aroma.ui.theme.currentLocale

/** The user has a [chosen] food at home. */
data class OfferedFood(val name: String, val chosen: Boolean)

/** [isGathering] until all recipes are [read], since only then the foods they use most are known. */
data class PantryUiState(
    val have: List<String> = emptyList(),
    val query: String = "",
    val words: List<OfferedFood> = emptyList(),
    val isGathering: Boolean = false,
    val meals: List<Meal> = emptyList(),
    val meal: Meal? = null,
    val matches: List<PantryMatch> = emptyList(),
    val staples: Set<Staple> = Staple.DEFAULT,
    val read: Int = 0,
    val total: Int = 0,
    val isLoaded: Boolean = false,
) {
    val isReading: Boolean get() = read < total
}

data class PantryActions(
    val onBack: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClear: () -> Unit = {},
    val onChooseMeal: (Meal?) -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onToggleStaple: (Staple) -> Unit = {},
    val onResetStaples: () -> Unit = {},
)

@Composable
internal fun PantryScreen(state: PantryUiState, actions: PantryActions) {
    var choosingStaples by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val besideList = rememberLazyListState()
    val header = rememberHeaderState(list)
    val chooseStaples = { choosingStaples = true }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panes = if (LocalWindowLayout.current.twoPanes) Panes.of(maxWidth) else null
        if (panes == null) {
            PantryList(list) {
                foods(state, actions, header, chooseStaples)
                recipes(state, actions, mealsTop = Space.s16)
            }
        } else {
            val besideTitle = WindowInsets.pageTop.asPaddingValues().calculateTopPadding() + TopBarHeight + NavigationGap - HeaderGap
            TwoPanes(
                panes,
                start = { PantryList(list) { foods(state, actions, header, chooseStaples) } },
                end = { PantryList(besideList, top = besideTitle) { recipes(state, actions, mealsTop = HeaderGap) } },
            )
        }
        TopBar(
            title = stringResource(R.string.pantry_title),
            collapsed = header.collapsed,
            columnWidth = panes?.total ?: ReadingWidth,
            scrolled = { maxOf(list.scrolledBeneath(), besideList.scrolledBeneath()) },
            navigation = { BackButton(actions.onBack) },
        )
    }
    if (choosingStaples) StaplesSheet(state.staples, actions, onDismiss = { choosingStaples = false })
}

@Composable
private fun PantryList(state: LazyListState, top: Dp = 0.dp, content: LazyListScope.() -> Unit) {
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
        contentPadding = PaddingValues(top = top, bottom = EndSpace + navigationInset),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

private fun LazyListScope.foods(state: PantryUiState, actions: PantryActions, header: HeaderState, onChooseStaples: () -> Unit) {
    item(key = "header") { Header(state, actions, header, Modifier.pageColumn()) }
    item(key = "words") { Words(state, actions, onChooseStaples, Modifier.pageColumn()) }
    // The words come from the recipes, so this shows even before a food is chosen.
    if (state.isReading) item(key = "reading") { Reading(state.read, state.total, Modifier.animateOpenRow(this).pageColumn()) }
}

private fun LazyListScope.recipes(state: PantryUiState, actions: PantryActions, mealsTop: Dp) {
    if (state.have.isNotEmpty() && state.meals.isNotEmpty()) {
        item(key = "meals") { Meals(state, actions, Modifier.animateOpenRow(this).pageColumn().padding(top = mealsTop)) }
    }
    when {
        !state.isLoaded -> Unit
        state.total == 0 -> note(R.string.recipes_empty_title)
        state.have.isEmpty() -> Unit
        state.matches.isNotEmpty() -> groups(state.matches, actions)
        state.isReading -> loading()
        state.meal != null -> note(R.string.recipes_no_results_title, R.string.recipes_all_kinds) { actions.onChooseMeal(null) }
        else -> note(R.string.pantry_none, R.string.action_clear, actions.onClear)
    }
}

private fun LazyListScope.note(
    @StringRes text: Int,
    @StringRes action: Int? = null,
    onAction: (() -> Unit)? = null,
) {
    item(key = "note") {
        EmptyState(
            text = stringResource(text),
            actionLabel = action?.let { stringResource(it) },
            onAction = onAction,
            modifier = Modifier.animateOpenRow(this).pageColumn().padding(top = HeaderGap),
        )
    }
}

private fun LazyListScope.groups(matches: List<PantryMatch>, actions: PantryActions) {
    matches.groupBy { it.fit }.entries.forEachIndexed { group, (fit, rows) ->
        item(key = "group-$fit") {
            SectionTitle(
                stringResource(fit.titleRes()),
                Modifier.animateOpenRow(this).pageColumn().padding(top = if (group == 0) HeaderGap else SectionGap),
            )
        }
        itemsIndexed(rows, key = { _, match -> "recipe-${match.recipe.id}" }) { index, match ->
            Match(
                match,
                actions,
                Modifier
                    .animateOpenRow(this)
                    .pageColumn()
                    .padding(start = PageMargin, end = PageMargin, bottom = if (index < rows.lastIndex) Space.s12 else 0.dp),
            )
        }
    }
}

@StringRes
private fun Fit.titleRes(): Int =
    when (this) {
        Fit.Ready -> R.string.pantry_ready
        Fit.Almost -> R.string.pantry_almost
        Fit.Partly -> R.string.pantry_partly
    }

@Composable
private fun Match(match: PantryMatch, actions: PantryActions, modifier: Modifier = Modifier) {
    val recipe = match.recipe
    val onOpen = { actions.onOpenRecipe(recipe) }
    val onMenu = { bounds: IntRect? -> actions.onRecipeMenu(recipe, bounds) }
    if (match.missing.isEmpty()) {
        RecipeRow(recipe, onClick = onOpen, onLongClick = onMenu, modifier = modifier)
    } else {
        RecipeRow(
            title = recipe.name,
            image = recipe.photo,
            onClick = onOpen,
            onLongClick = onMenu,
            meta = listOf(pluralStringResource(R.plurals.pantry_missing, match.missing.size, spokenList(match.missing))),
            modifier = modifier,
        )
    }
}

private fun LazyListScope.loading() {
    items(LOADING_ROWS) { index ->
        SkeletonRow(
            Modifier
                .skeletonRow(this)
                .pageColumn()
                .padding(start = PageMargin, end = PageMargin, top = if (index == 0) HeaderGap else Space.s12),
        )
    }
}

private const val LOADING_ROWS = 3

@Composable
private fun Header(state: PantryUiState, actions: PantryActions, header: HeaderState, modifier: Modifier = Modifier) {
    val subtitle =
        if (state.have.isEmpty()) {
            stringResource(R.string.pantry_start)
        } else {
            val count = pluralStringResource(R.plurals.recipe_count, state.matches.size, state.matches.size)
            listOfNotNull(count, state.meal?.let { mealLabel(it) }).joinToString(SEPARATOR)
        }
    Column(modifier) {
        LargeHeader(
            title = stringResource(R.string.pantry_title),
            state = header,
            navigation = { BackButton(actions.onBack) },
            subtitle = {
                Box(Modifier.announcesChanges()) {
                    RollingText(subtitle, style = AromaTheme.type.subtitle)
                }
            },
        )
        AddField(
            value = state.query,
            onValueChange = actions.onQueryChange,
            placeholder = stringResource(R.string.pantry_add_hint),
            onAdd = actions.onAdd,
            addLabel = stringResource(R.string.action_add),
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
        )
    }
}

@Composable
private fun Words(state: PantryUiState, actions: PantryActions, onChooseStaples: () -> Unit, modifier: Modifier = Modifier) {
    val typing = state.query.isNotBlank()
    Column(modifier.padding(top = Space.s12)) {
        AnimatedVisibility(visible = !typing && state.have.isNotEmpty(), enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
            Row(Modifier.padding(start = PageMargin, end = PageMargin), verticalAlignment = Alignment.CenterVertically) {
                GroupHead(stringResource(R.string.pantry_yours), Modifier.weight(1f))
                TextAction(stringResource(R.string.action_clear), actions.onClear)
            }
        }
        val shown =
            when {
                typing -> Cloud.Typed
                state.isGathering -> Cloud.Gathering
                else -> Cloud.Offered
            }
        AnimatedContent(
            targetState = shown to state.words,
            contentKey = { it.first },
            transitionSpec = { fadeIn(Motion.after()) togetherWith fadeOut(Motion.edge()) using SizeTransform(clip = false) },
            label = "words",
        ) { (cloud, words) ->
            WordCloud(cloud, words, actions.onToggle)
        }
        Staples(state.staples, onChooseStaples, Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s4))
    }
}

private enum class Cloud { Offered, Gathering, Typed }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun WordCloud(cloud: Cloud, words: List<OfferedFood>, onToggle: (String) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val glides = cloud == Cloud.Offered
    val glide = BoundsTransform { _, _ -> Motion.state() }
    LookaheadScope {
        FlowRow(Modifier.padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            words.forEach { word ->
                key(word.name) {
                    Segment(
                        text = word.name,
                        selected = word.chosen,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggle(word.name)
                        },
                        modifier = if (glides) Modifier.animateBounds(this@LookaheadScope, boundsTransform = glide) else Modifier,
                    )
                }
            }
            if (cloud == Cloud.Gathering) GatheringWords.forEach { width -> WordSkeleton(width) }
        }
    }
}

@Composable
private fun WordSkeleton(width: Dp) {
    Box(Modifier.height(TouchTarget), contentAlignment = Alignment.Center) {
        Skeleton(Modifier.size(width, PillHeight), shape = CircleShape)
    }
}

private val GatheringWords = listOf(96.dp, 64.dp, 104.dp, 80.dp, 72.dp, 112.dp, 88.dp, 60.dp, 100.dp, 76.dp)

@Composable
private fun Staples(staples: Set<Staple>, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val locale = currentLocale()
    val names = Staple.entries.filter { it in staples }.map { stringResource(it.labelRes()) }
    val listed =
        if (names.size > MOST_NAMED) {
            pluralStringResource(
                R.plurals.pantry_staples_more,
                names.size - NAMED,
                names.take(NAMED).joinToString(", "),
                names.size - NAMED,
            )
        } else {
            spokenList(names)
        }
    val sentence =
        if (names.isEmpty()) {
            stringResource(R.string.pantry_staples_none)
        } else {
            pluralStringResource(R.plurals.pantry_staples, names.size, listed)
        }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.Center) {
        Text(sentence.replaceFirstChar { it.titlecase(locale) }, style = AromaTheme.type.meta)
        TextAction(stringResource(R.string.action_change), onChange, inline = true)
    }
}

private const val MOST_NAMED = 5
private const val NAMED = 3

@Composable
private fun Meals(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier) {
    val choices = listOf(null) + state.meals
    SelectionRow(
        options = choices.map { meal -> if (meal == null) stringResource(R.string.recipes_all_kinds) else mealLabel(meal) },
        selectedIndex = choices.indexOf(state.meal),
        onSelect = { actions.onChooseMeal(choices[it]) },
        modifier = modifier,
    )
}

@Composable
private fun Reading(read: Int, total: Int, modifier: Modifier = Modifier) {
    RollingText(
        text = stringResource(R.string.pantry_reading) + SEPARATOR + stringResource(R.string.pantry_read, read, total),
        style = AromaTheme.type.meta,
        modifier = modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
    )
}

@Composable
private fun StaplesSheet(staples: Set<Staple>, actions: PantryActions, onDismiss: () -> Unit) {
    val locale = currentLocale()
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.pantry_staples_title),
        titleAction = { ResetAction(visible = staples != Staple.DEFAULT, onReset = actions.onResetStaples) },
    ) {
        SheetGroups {
            Pills {
                Staple.entries.forEach { staple ->
                    Segment(
                        text = stringResource(staple.labelRes()).replaceFirstChar { it.titlecase(locale) },
                        selected = staple in staples,
                        onClick = { actions.onToggleStaple(staple) },
                    )
                }
            }
        }
    }
}
