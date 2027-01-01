package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.Meal
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.DAY_PICKER_DAYS
import app.aroma.ui.components.DayPicker
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.MealChoice
import app.aroma.ui.components.NothingFound
import app.aroma.ui.components.OpeningPill
import app.aroma.ui.components.Pills
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.TextAction
import app.aroma.ui.components.fadeThrough
import app.aroma.ui.components.goneBelowHead
import app.aroma.ui.components.keyboardCrowds
import app.aroma.ui.components.mealLabel
import app.aroma.ui.components.rememberSearchResults
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.components.scrollsInSheet
import app.aroma.ui.components.weekdayShort
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.time.DayOfWeek
import java.time.LocalDate

private enum class Choosing { Day, Meal }

/** The dish comes first. Day and meal are set already and can be changed above it. */
@Composable
internal fun AddMealSheet(
    date: LocalDate,
    today: LocalDate,
    hasRecipes: Boolean,
    search: PlanSearchState,
    onSearch: (String) -> Unit,
    onAdd: (LocalDate, Meal, RecipeSummary?, String, String) -> Unit,
    onAddRecipe: () -> Unit,
    onDismiss: () -> Unit,
) {
    var day by rememberSaveable { mutableStateOf(date) }
    var meal by rememberSaveable { mutableStateOf(Meal.Dinner) }
    var choosing by rememberSaveable { mutableStateOf<Choosing?>(null) }
    var byName by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val otherWay =
        when {
            !hasRecipes -> R.string.recipes_add
            byName -> R.string.plan_choose_recipe
            else -> R.string.plan_without_recipe
        }
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.plan_dish),
        titleAction = { hideThen ->
            TextAction(stringResource(otherWay), { if (hasRecipes) byName = !byName else hideThen(onAddRecipe) })
        },
    ) { hideThen ->
        // While somebody types in a low window, day and meal make room for that.
        val typing = keyboardCrowds()
        Column(Modifier.weight(1f, fill = false)) {
            if (!typing) {
                Pills(Modifier.padding(top = Space.s20)) {
                    OpeningPill(shortDay(day, today), choosing == Choosing.Day, { choosing = Choosing.Day.takeIf { choosing != it } })
                    OpeningPill(mealLabel(meal), choosing == Choosing.Meal, { choosing = Choosing.Meal.takeIf { choosing != it } })
                }
                AnimatedContent(choosing, transitionSpec = { fadeThrough() }, label = "planWhen") { open ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .scrollsInSheet()
                            .padding(top = if (open == null) 0.dp else Space.s16),
                    ) {
                        when (open) {
                            Choosing.Day -> {
                                // A week that is further ahead shows its own days.
                                val first = if (date < today.plusDays(DAY_PICKER_DAYS)) today else date.with(DayOfWeek.MONDAY)
                                DayPicker(
                                    today = today,
                                    selected = day,
                                    onSelect = {
                                        day = it
                                        choosing = null
                                    },
                                    first = first,
                                )
                            }

                            Choosing.Meal -> {
                                MealChoice(meal, onSelect = {
                                    meal = it
                                    choosing = null
                                })
                            }

                            null -> {}
                        }
                    }
                }
            }
            // Before there is a recipe to choose, a dish is planned by its name.
            AnimatedContent(
                targetState = byName || !hasRecipes,
                transitionSpec = { fadeThrough() },
                modifier = Modifier.weight(1f, fill = false),
                label = "planDish",
            ) { named ->
                if (named) {
                    NoteForm(
                        title = title,
                        onTitleChange = { title = it },
                        note = note,
                        onNoteChange = { note = it },
                        onPlan = { hideThen { onAdd(day, meal, null, title, note) } },
                        hasButton = !typing,
                    )
                } else {
                    RecipePicker(
                        search = search,
                        tight = typing,
                        meal = meal,
                        onSearch = onSearch,
                        onPick = { recipe -> hideThen { onAdd(day, meal, recipe, "", "") } },
                        onByName = {
                            title = search.query.trim()
                            byName = true
                        },
                    )
                }
            }
        }
    }
}

/** "Heute", "Morgen" or "Do, 26. Nov.". */
@Composable
private fun shortDay(day: LocalDate, today: LocalDate): String {
    val locale = currentLocale()
    return when (day) {
        today -> stringResource(R.string.home_today)
        today.plusDays(1) -> stringResource(R.string.home_tomorrow)
        else -> remember(day, locale) { "${weekdayShort(day, locale)}, ${writtenDate(day, "MMMd", locale)}" }
    }
}

/** What suits the [meal] comes first, as long as nobody searches. A [tight] sheet has no room around the field. */
@Composable
private fun RecipePicker(
    search: PlanSearchState,
    tight: Boolean,
    meal: Meal,
    onSearch: (String) -> Unit,
    onPick: (RecipeSummary) -> Unit,
    onByName: () -> Unit,
) {
    val list = rememberSearchResults(search.query)
    val found =
        remember(search.results, search.query.isBlank(), meal) {
            search.results?.let { all -> if (search.query.isBlank()) all.sortedByDescending(meal::suits) else all }
        }
    val (above, below) = if (tight) 0.dp to 0.dp else Space.s16 to Space.s8
    Column {
        SearchField(
            value = search.query,
            onValueChange = onSearch,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = above, bottom = below),
        )
        when {
            found == null -> {
                Column(Modifier.padding(horizontal = PageMargin)) {
                    repeat(LOADING_ROWS) { SkeletonRow(Modifier.padding(vertical = Space.s12)) }
                }
            }

            found.isEmpty() -> {
                NothingFound(
                    text = stringResource(R.string.plan_search_empty),
                    actionLabel = stringResource(R.string.plan_without_recipe),
                    onAction = onByName,
                )
            }

            else -> {
                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(bottom = PageMargin),
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .heightIn(max = ResultsMaxHeight)
                            .goneBelowHead(list::scrolledBeneath),
                ) {
                    items(found) { recipe ->
                        RecipeRow(
                            recipe,
                            onClick = { onPick(recipe) },
                            modifier = Modifier.padding(horizontal = PageMargin, vertical = Space.s8),
                        )
                    }
                }
            }
        }
    }
}

private const val LOADING_ROWS = 4
private val ResultsMaxHeight = 460.dp

/** Without a button the keyboard plans the dish. */
@Composable
private fun NoteForm(
    title: String,
    onTitleChange: (String) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    onPlan: () -> Unit,
    hasButton: Boolean,
) {
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { titleFocus.requestFocus() }
    val scroll = rememberScrollState()
    Column {
        Column(
            Modifier
                .weight(1f, fill = false)
                .scrollsInSheet(scroll)
                .padding(start = PageMargin, end = PageMargin, top = Space.s16),
            verticalArrangement = Arrangement.spacedBy(Space.s12),
        ) {
            LabeledTextField(
                value = title,
                onValueChange = onTitleChange,
                label = null,
                placeholder = stringResource(R.string.plan_note_title),
                fieldModifier = Modifier.focusRequester(titleFocus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
            LabeledTextField(
                value = note,
                onValueChange = onNoteChange,
                label = null,
                placeholder = stringResource(R.string.plan_note_text),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onSubmit = { if (title.isNotBlank()) onPlan() },
            )
        }
        if (hasButton) {
            SheetFooter(more = scroll::canScrollForward) {
                SheetButton(
                    stringResource(R.string.action_plan),
                    onPlan,
                    enabled = title.isNotBlank(),
                    missing = stringResource(R.string.plan_name_missing),
                )
            }
        }
    }
}
