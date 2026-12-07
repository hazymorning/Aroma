package app.aroma.feature.pantry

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Fit
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Staple
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.Panes
import app.aroma.ui.components.PillField
import app.aroma.ui.components.Pills
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SelectionRow
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.TopBarHeight
import app.aroma.ui.components.TwoPanes
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.components.rememberFullSheetState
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
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.TouchTarget

/** A tappable food; [chosen] means the user has it at hand. */
data class OfferedFood(val name: String, val chosen: Boolean)

/**
 * [words] holds the most used foods plus typed extras, or the matches for [query] while typing.
 * [isGathering] lasts until the most used foods are known; [read] and [total] track indexing.
 */
data class PantryUiState(
    val have: List<String> = emptyList(),
    val query: String = "",
    val words: List<OfferedFood> = emptyList(),
    val isGathering: Boolean = false,
    val meals: List<Meal> = emptyList(),
    val meal: Meal? = null,
    val matches: List<PantryMatch> = emptyList(),
    val staples: Set<Staple> = Staple.DEFAULT,
    val recipes: Int = 0,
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

/** Recipes grouped by how much of them is at hand, re-sorted on every tap. */
@Composable
fun PantryScreen(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier) {
    var choosingStaples by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    // Beside the foods, the recipes scroll on their own.
    val found = rememberLazyListState()
    val header = rememberHeaderState()
    val density = LocalDensity.current
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Stop above the keyboard so the whole list stays reachable while typing.
    val aboveKeyboard = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars))
    val chooseStaples = { choosingStaples = true }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val panes = if (LocalWindowLayout.current.twoPanes) Panes.of(maxWidth) else null
        if (panes == null) {
            LazyColumn(
                state = list,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .then(aboveKeyboard),
                contentPadding = PaddingValues(bottom = EndSpace + navigationInset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "header") { Header(state, actions, header, Modifier.pageColumn()) }
                item(key = "words") { Words(state, actions, onChooseStaples = chooseStaples, Modifier.pageColumn()) }
                // Shown even before anything is chosen, since the words come from the recipes being read.
                if (state.isReading) {
                    item(key = "reading") { Reading(state.read, state.total, Modifier.animateOpenRow(this).pageColumn()) }
                }
                if (state.have.isNotEmpty() && state.meals.isNotEmpty()) {
                    item(key = "meals") { Meals(state, actions, Modifier.animateOpenRow(this).pageColumn()) }
                }
                if (state.have.isNotEmpty()) results(state, actions) else status(state)
            }
        } else {
            // The first recipes stand level with the title beside them; each brings HeaderGap above it.
            val besideTitle = with(density) { WindowInsets.pageTop.getTop(this).toDp() } + TopBarHeight + NavigationGap - HeaderGap
            // What is at hand on the left, and on the right what it cooks, changing with every tap.
            TwoPanes(
                panes,
                start = {
                    LazyColumn(
                        state = list,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .then(aboveKeyboard),
                        contentPadding = PaddingValues(bottom = EndSpace + navigationInset),
                    ) {
                        item(key = "header") { Header(state, actions, header) }
                        item(key = "words") { Words(state, actions, onChooseStaples = chooseStaples) }
                        if (state.isReading) {
                            item(key = "reading") { Reading(state.read, state.total, Modifier.animateOpenRow(this)) }
                        }
                    }
                },
                end = {
                    LazyColumn(
                        state = found,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .then(aboveKeyboard),
                        contentPadding = PaddingValues(top = besideTitle, bottom = EndSpace + navigationInset),
                    ) {
                        if (state.have.isNotEmpty() && state.meals.isNotEmpty()) {
                            item(key = "meals") { Meals(state, actions, Modifier.animateOpenRow(this), top = HeaderGap) }
                        }
                        if (state.have.isNotEmpty()) results(state, actions) else status(state)
                    }
                },
            )
        }
        TopBar(
            title = stringResource(R.string.pantry_title),
            collapsed = header.collapsed,
            raised = list.canScrollBackward || found.canScrollBackward,
            columnWidth = panes?.total ?: ReadingWidth,
            scrolled = { maxOf(list.scrolledBeneath(), found.scrolledBeneath()) },
            navigation = { BackButton(actions.onBack) },
        )
    }
    if (choosingStaples) StaplesSheet(state.staples, actions, onDismiss = { choosingStaples = false })
}

/** The subtitle is a polite live region so TalkBack announces the changing match count. */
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
                Box(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    RollingText(subtitle, style = AromaTheme.type.subtitle)
                }
            },
        )
        PillField(
            value = state.query,
            onValueChange = actions.onQueryChange,
            placeholder = stringResource(R.string.pantry_add_hint),
            leadingIcon = R.drawable.ic_add,
            imeAction = ImeAction.Done,
            onSubmit = actions.onAdd,
            capitalization = KeyboardCapitalization.Sentences,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
            trailing =
                if (state.query.isNotBlank()) {
                    { IconButton(R.drawable.ic_check, stringResource(R.string.pantry_add), actions.onAdd) }
                } else {
                    null
                },
        )
    }
}

/** Skeletons stand in during the first read so the words appear together rather than shuffling in. */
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
        // Crossfade only between cloud kinds; within one, words update in place.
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

/** [Gathering] shows skeleton pills until the offered words are known. */
private enum class Cloud { Offered, Gathering, Typed }

/** Only offered words animate to make room for new ones; typed results just change. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun WordCloud(cloud: Cloud, words: List<OfferedFood>, onToggle: (String) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val glide = BoundsTransform { _, _ -> Motion.state() }
    LookaheadScope {
        FlowRow(modifier.padding(horizontal = PageMargin), horizontalArrangement = Arrangement.spacedBy(Space.s8)) {
            words.forEach { word ->
                key(word.name) {
                    Segment(
                        text = word.name,
                        selected = word.chosen,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onToggle(word.name)
                        },
                        modifier =
                            if (cloud ==
                                Cloud.Offered
                            ) {
                                Modifier.animateBounds(this@LookaheadScope, boundsTransform = glide)
                            } else {
                                Modifier
                            },
                        filled = true,
                    )
                }
            }
            if (cloud == Cloud.Gathering) GatheringWords.forEach { width -> WordSkeleton(width) }
        }
    }
}

/** Uses a word's touch-target height so rows keep their size when the words arrive. */
@Composable
private fun WordSkeleton(width: Dp) {
    Box(Modifier.height(TouchTarget), contentAlignment = Alignment.Center) {
        Skeleton(Modifier.size(width, WordHeight), shape = CircleShape)
    }
}

/** Placeholder pill widths, about three lines' worth. */
private val GatheringWords = listOf(96.dp, 64.dp, 104.dp, 80.dp, 72.dp, 112.dp, 88.dp, 60.dp, 100.dp, 76.dp)

/** Matches the visible height of a word pill. */
private val WordHeight = 36.dp

/** The staples as one sentence, with the change action inline at its end. */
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
            stringResource(
                R.string.pantry_staples_none,
            )
        } else {
            pluralStringResource(R.plurals.pantry_staples, names.size, listed)
        }
    // FlowRow lets the action follow the sentence or wrap onto its own line.
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.Center) {
        Text(sentence.replaceFirstChar { it.titlecase(locale) }, style = AromaTheme.type.meta)
        TextAction(stringResource(R.string.pantry_staples_change), onChange, inline = true)
    }
}

/** Up to [MOST_NAMED] staples are named; beyond that, [NAMED] are named and the rest counted. */
private const val MOST_NAMED = 5
private const val NAMED = 3

/** [top] is the room above the choices: less under the foods, as much as a result's above it beside them. */
@Composable
private fun Meals(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier, top: Dp = Space.s16) {
    val options = listOf(stringResource(R.string.recipes_all_kinds)) + state.meals.map { mealLabel(it) }
    SelectionRow(
        options = options,
        selectedIndex = state.meal?.let { state.meals.indexOf(it) + 1 } ?: 0,
        onSelect = { index -> actions.onChooseMeal(state.meals.getOrNull(index - 1)) },
        modifier = modifier.padding(top = top),
    )
}

/** Shows skeleton rows while recipes are still being read and nothing matches yet. */
private fun LazyListScope.results(state: PantryUiState, actions: PantryActions) {
    when {
        !state.isLoaded -> loading()
        state.recipes == 0 && !state.isReading -> status(state)
        state.matches.isEmpty() -> if (state.isReading) loading() else nothing(state, actions)
        else -> groups(state, actions)
    }
}

/** Empty state for a collection without recipes. */
private fun LazyListScope.status(state: PantryUiState) {
    if (state.isLoaded && state.recipes == 0 && !state.isReading) {
        item(key = "empty") {
            EmptyState(stringResource(R.string.recipes_empty_title), Modifier.animateOpenRow(this).padding(top = HeaderGap))
        }
    }
}

private fun LazyListScope.groups(state: PantryUiState, actions: PantryActions) {
    var first = true
    Groups.forEach { (fit, title) ->
        val rows = state.matches.filter { it.fit == fit }
        if (rows.isEmpty()) return@forEach
        val top = if (first) HeaderGap else SectionGap
        first = false
        item(key = "group-$fit") {
            SectionTitle(
                stringResource(title),
                Modifier
                    .animateOpenRow(this)
                    .pageColumn()
                    .padding(top = top, bottom = SectionTitleGap),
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

private val Groups = listOf(Fit.Ready to R.string.pantry_ready, Fit.Almost to R.string.pantry_almost, Fit.Partly to R.string.pantry_partly)

/** Complete matches show the usual meta; the others list what is missing instead. */
@Composable
private fun Match(match: PantryMatch, actions: PantryActions, modifier: Modifier = Modifier) {
    val recipe = match.recipe
    if (match.missing.isEmpty()) {
        RecipeRow(
            recipe = recipe,
            onClick = { actions.onOpenRecipe(recipe) },
            onLongClick = { actions.onRecipeMenu(recipe, it) },
            modifier = modifier,
        )
    } else {
        RecipeRow(
            title = recipe.name,
            image = recipe.photo,
            onClick = { actions.onOpenRecipe(recipe) },
            onLongClick = { actions.onRecipeMenu(recipe, it) },
            meta = listOf(pluralStringResource(R.plurals.pantry_missing, match.missing.size, spokenList(match.missing))),
            modifier = modifier,
        )
    }
}

/** With a meal filter, offers to drop it; otherwise offers to clear the pantry. */
private fun LazyListScope.nothing(state: PantryUiState, actions: PantryActions) {
    item(key = "nothing") {
        val modifier = Modifier.animateOpenRow(this).padding(top = HeaderGap)
        if (state.meal != null) {
            EmptyState(
                text = stringResource(R.string.recipes_no_results_title),
                actionLabel = stringResource(R.string.recipes_all_kinds),
                onAction = { actions.onChooseMeal(null) },
                modifier = modifier,
            )
        } else {
            EmptyState(
                text = stringResource(R.string.pantry_none),
                actionLabel = stringResource(R.string.action_clear),
                onAction = actions.onClear,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun Reading(read: Int, total: Int, modifier: Modifier = Modifier) {
    RollingText(
        text = stringResource(R.string.pantry_reading) + SEPARATOR + stringResource(R.string.pantry_read, read, total),
        style = AromaTheme.type.meta,
        modifier = modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
    )
}

/** Skeleton rows shaped like recipe rows. */
private fun LazyListScope.loading() {
    items(LOADING_ROWS) { index ->
        Row(
            Modifier
                .skeletonRow(this)
                .pageColumn()
                .padding(start = PageMargin, end = PageMargin, top = if (index == 0) HeaderGap else Space.s12),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Skeleton(Modifier.size(ThumbnailSize), shape = AromaTheme.shapes.thumbnail)
            Column(Modifier.padding(start = Space.s16).weight(1f)) {
                SkeletonLine(Modifier.fillMaxWidth(TITLE_SHARE))
                SkeletonLine(Modifier.padding(top = Space.s8).fillMaxWidth(META_SHARE))
            }
        }
    }
}

private const val LOADING_ROWS = 3
private const val TITLE_SHARE = 0.7f
private const val META_SHARE = 0.4f

/** Changes apply at once to the page behind; reset shows only for non-default staples. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StaplesSheet(staples: Set<Staple>, actions: PantryActions, onDismiss: () -> Unit) {
    val locale = currentLocale()
    AromaBottomSheet(
        onDismissRequest = onDismiss,
        title = stringResource(R.string.pantry_staples_title),
        sheetState = rememberFullSheetState(),
        titleAction = {
            AnimatedVisibility(visible = staples != Staple.DEFAULT, enter = fadeIn(Motion.edge()), exit = fadeOut(Motion.edge())) {
                TextAction(stringResource(R.string.recipes_reset), onClick = actions.onResetStaples)
            }
        },
    ) {
        SheetGroups {
            Pills {
                Staple.entries.forEach { staple ->
                    Segment(
                        text = stringResource(staple.labelRes()).replaceFirstChar { it.titlecase(locale) },
                        selected = staple in staples,
                        onClick = { actions.onToggleStaple(staple) },
                        filled = true,
                    )
                }
            }
        }
    }
}
