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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Fit
import app.aroma.core.model.Meal
import app.aroma.core.model.PantryMatch
import app.aroma.core.model.RecipeSummary
import app.aroma.core.model.Staple
import app.aroma.data.AromaError
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.AromaPullToRefreshBox
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.ErrorState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.OfflineNotice
import app.aroma.ui.components.PillField
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.SEPARATOR
import app.aroma.ui.components.SectionTitle
import app.aroma.ui.components.Segment
import app.aroma.ui.components.SegmentGap
import app.aroma.ui.components.SelectionRow
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.animateOpenRow
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.labelRes
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.skeletonRow
import app.aroma.ui.components.spokenList
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.ContentMaxWidth
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.SectionGap
import app.aroma.ui.theme.SectionTitleGap
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import app.aroma.ui.theme.TouchTarget

/** A food to tap, [name], and whether the user said they have it. */
data class OfferedFood(val name: String, val chosen: Boolean)

/**
 * What the user has at hand, [have], in the order they said it, and the recipes it goes into, [matches], the
 * best first. [words] are the foods to tap: before anything is typed, the most used of the recipes, in places
 * they keep, and what was typed besides; while something is typed, [query], those that fit it. While the
 * recipes are read for the first time, what is most used is not known yet: the page is [isGathering] them.
 * [meals] are the kinds of dish the household files recipes under, [meal] the one chosen. The index of the
 * recipes has [read] of [total] while it fills; [recipes] is how many it holds.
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
    val total: Int? = null,
    val isLoaded: Boolean = false,
    val isRefreshing: Boolean = false,
    val isOffline: Boolean = false,
    val error: AromaError? = null,
) {
    val isReading: Boolean get() = total != null && read < total
}

data class PantryActions(
    val onBack: () -> Unit = {},
    val onQueryChange: (String) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onClear: () -> Unit = {},
    val onChooseMeal: (Meal?) -> Unit = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary) -> Unit = {},
    val onToggleStaple: (Staple) -> Unit = {},
    val onResetStaples: () -> Unit = {},
    val onRefresh: () -> Unit = {},
)

/**
 * What can I cook: a field and the foods of the user's recipes as words to tap, what always counts as there,
 * the kind of dish, and under it the recipes in three groups, all there, almost all there and the rest, each
 * saying what it still needs. Every tap orders them anew where they stand. The staples wait a level down.
 */
@Composable
fun PantryScreen(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier) {
    var choosingStaples by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val header = rememberHeaderState()
    val navigationInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier.fillMaxSize()) {
        AromaPullToRefreshBox(isRefreshing = state.isRefreshing, onRefresh = actions.onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = list,
                modifier =
                    Modifier
                        .fillMaxSize()
                        // While typing, the page ends above the keyboard, so all of it can still be brought into view.
                        .windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.navigationBars)),
                contentPadding = PaddingValues(bottom = EndSpace + navigationInset),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                item(key = "header") { Header(state, actions, header, Modifier.measure()) }
                item(key = "words") { Words(state, actions, onChooseStaples = { choosingStaples = true }, Modifier.measure()) }
                // From the first moment, also before anything is chosen: the words to tap come as the recipes do.
                if (state.isReading) {
                    item(key = "reading") { Reading(state.read, state.total ?: 0, Modifier.animateOpenRow(this).measure()) }
                }
                if (state.have.isNotEmpty() && state.meals.isNotEmpty()) {
                    item(key = "meals") { Meals(state, actions, Modifier.animateOpenRow(this).measure()) }
                }
                if (state.have.isNotEmpty()) results(state, actions) else status(state, actions)
            }
        }
        TopBar(
            title = stringResource(R.string.pantry_title),
            collapsed = header.collapsed,
            raised = list.canScrollBackward,
            scrolled = list::scrolledBeneath,
            navigation = { BackButton(actions.onBack) },
        )
    }
    if (choosingStaples) StaplesSheet(state.staples, actions, onDismiss = { choosingStaples = false })
}

/** The page keeps a reading measure on wide screens. */
private fun Modifier.measure(): Modifier = widthIn(max = ContentMaxWidth).fillMaxWidth()

/**
 * The title, and under it how to begin, or how many recipes go with what is at hand, "14 Rezepte · Abendessen",
 * which TalkBack says as it changes; then the field to add a food, 16 dp under the head.
 */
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
        if (state.isOffline) OfflineNotice(Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12))
    }
}

/**
 * The foods as words to tap, a tap taking one or giving it back where it stands, with a tick the phone gives.
 * While the recipes are read for the first time, pills in the shape of words stand in their place, so the words
 * do not change places as recipes come in; they come once, all at once. What was typed besides comes in at the
 * front as the others make room. While something is typed, the words that fit it take the place of the others.
 * While something is chosen, "Leeren" stands at the end of the group's head. Under the words, what always
 * counts as there, with the way to change it.
 */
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
        // Each kind of cloud fades into the next; within one, the words change where they stand.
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

/** What the words show: the ones offered, pills standing in for them while they are gathered, or those that fit what is typed. */
private enum class Cloud { Offered, Gathering, Typed }

/** The words of one [cloud]; only the offered ones make room for a word that comes, the typed ones simply change. */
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

/** A pill in the shape of a word, in a word's target. */
@Composable
private fun WordSkeleton(width: Dp) {
    Box(Modifier.height(TouchTarget), contentAlignment = Alignment.Center) {
        Skeleton(Modifier.size(width, WordHeight), shape = CircleShape)
    }
}

/** The widths of the pills standing in for words while they are gathered, three lines' worth. */
private val GatheringWords = listOf(96.dp, 64.dp, 104.dp, 80.dp, 72.dp, 112.dp, 88.dp, 60.dp, 100.dp, 76.dp)

/** As tall as a word's pill. */
private val WordHeight = 36.dp

/** "Salz, Pfeffer, Öl, Wasser und Gewürze hast du immer da.", and the way to change it at its end. */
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
    // The action keeps to the end of the sentence's last line, or starts a line of its own on the margin.
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(Space.s4), verticalArrangement = Arrangement.Center) {
        Text(sentence.replaceFirstChar { it.titlecase(locale) }, style = AromaTheme.type.meta)
        TextAction(stringResource(R.string.pantry_staples_change), onChange, inline = true)
    }
}

/** Up to this many staples go by name; more are named this many and counted. */
private const val MOST_NAMED = 5
private const val NAMED = 3

/** The kinds of dish to narrow by, all of them first, flush with the field and the words. */
@Composable
private fun Meals(state: PantryUiState, actions: PantryActions, modifier: Modifier = Modifier) {
    val options = listOf(stringResource(R.string.recipes_all_kinds)) + state.meals.map { mealLabel(it) }
    SelectionRow(
        options = options,
        selectedIndex = state.meal?.let { state.meals.indexOf(it) + 1 } ?: 0,
        onSelect = { index -> actions.onChooseMeal(state.meals.getOrNull(index - 1)) },
        modifier = modifier.padding(top = Space.s16),
    )
}

/**
 * The recipes in their groups, 24 dp under what chooses them; while the recipes are read, rows in the
 * shape of what comes stand where nothing shows yet.
 */
private fun LazyListScope.results(state: PantryUiState, actions: PantryActions) {
    when {
        !state.isLoaded -> loading()
        state.error != null && state.recipes == 0 -> status(state, actions)
        state.recipes == 0 && !state.isReading -> status(state, actions)
        state.matches.isEmpty() -> if (state.isReading) loading() else nothing(state, actions)
        else -> groups(state, actions)
    }
}

/**
 * What stands in for the recipes where there are none to go by: Mealie could not be asked and the phone has
 * none, or the collection has none yet. Out of reach, the quiet line in the head says so already.
 */
private fun LazyListScope.status(state: PantryUiState, actions: PantryActions) {
    when {
        state.error != null && state.recipes == 0 -> {
            item(key = "error") {
                ErrorState(state.error, onRetry = actions.onRefresh, modifier = Modifier.animateOpenRow(this).padding(top = HeaderGap))
            }
        }

        state.isLoaded && state.recipes == 0 && !state.isReading && !state.isOffline -> {
            item(key = "empty") {
                EmptyState(stringResource(R.string.recipes_empty_title), Modifier.animateOpenRow(this).padding(top = HeaderGap))
            }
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
                    .measure()
                    .padding(top = top, bottom = SectionTitleGap),
            )
        }
        itemsIndexed(rows, key = { _, match -> "recipe-${match.recipe.id}" }) { index, match ->
            Match(
                match,
                actions,
                Modifier
                    .animateOpenRow(this)
                    .measure()
                    .padding(start = PageMargin, end = PageMargin, bottom = if (index < rows.lastIndex) Space.s12 else 0.dp),
            )
        }
    }
}

private val Groups = listOf(Fit.Ready to R.string.pantry_ready, Fit.Almost to R.string.pantry_almost, Fit.Partly to R.string.pantry_partly)

/** A recipe as a row: what is all there shows its time, what is not says what it still needs. */
@Composable
private fun Match(match: PantryMatch, actions: PantryActions, modifier: Modifier = Modifier) {
    val recipe = match.recipe
    if (match.missing.isEmpty()) {
        RecipeRow(
            recipe = recipe,
            onClick = { actions.onOpenRecipe(recipe) },
            onLongClick = { actions.onRecipeMenu(recipe) },
            modifier = modifier,
        )
    } else {
        RecipeRow(
            title = recipe.name,
            image = recipe.image,
            onClick = { actions.onOpenRecipe(recipe) },
            onLongClick = { actions.onRecipeMenu(recipe) },
            meta = listOf(pluralStringResource(R.plurals.pantry_missing, match.missing.size, spokenList(match.missing))),
            modifier = modifier,
        )
    }
}

/** Nothing goes with what is at hand: in the kind of dish chosen, which can be let go of, or at all. */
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

/** "Aroma liest deine Rezepte · 120 von 340": the figures roll as the recipes come in. */
@Composable
private fun Reading(read: Int, total: Int, modifier: Modifier = Modifier) {
    RollingText(
        text = stringResource(R.string.pantry_reading) + SEPARATOR + stringResource(R.string.pantry_read, read, total),
        style = AromaTheme.type.meta,
        modifier = modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
    )
}

/** Rows in the shape of what is coming: a photo and two lines. */
private fun LazyListScope.loading() {
    items(LOADING_ROWS) { index ->
        Row(
            Modifier
                .skeletonRow(this)
                .measure()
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

/**
 * What always counts as there, a level down: the staples as words to tap, every one in sight, each change at
 * once on the page behind. "Zurücksetzen" stands at the end of the title while the choice is not the first one.
 */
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
        FlowRow(
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s12, bottom = Space.s24),
            horizontalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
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
