package app.aroma.feature.mealplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.MealGroup
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.SkeletonRow
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.rememberSearchResults
import app.aroma.ui.components.weekday
import app.aroma.ui.components.writtenDate
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.currentLocale
import java.time.LocalDate

@Composable
internal fun AddMealSheet(
    date: LocalDate,
    today: LocalDate,
    hasRecipes: Boolean,
    search: PlanSearchState,
    onSearch: (String) -> Unit,
    onAdd: (Meal, RecipeSummary?, String, String) -> Unit,
    onAddRecipe: () -> Unit,
    onDismiss: () -> Unit,
) {
    var meal by rememberSaveable { mutableStateOf(Meal.Dinner) }
    var byName by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val locale = currentLocale()
    val heading =
        when (date) {
            today -> stringResource(R.string.plan_for_today)
            today.plusDays(1) -> stringResource(R.string.plan_for_tomorrow)
            else -> stringResource(R.string.plan_for_day, weekday(date, locale))
        }
    // The title names only the weekday, so the date tells this week's day from next week's.
    val day = remember(date, locale) { writtenDate(date, "MMMMd", locale) }
    val otherWay =
        when {
            !hasRecipes -> R.string.recipes_add
            byName -> R.string.plan_choose_recipe
            else -> R.string.plan_without_recipe
        }
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = heading,
        meta = { Text(day, style = AromaTheme.type.bodySmall) },
    ) { hideThen ->
        SheetGroups {
            MealGroup(meal, onSelect = { meal = it })
            SheetGroup(
                title = stringResource(R.string.plan_dish_title),
                actionLabel = stringResource(otherWay),
                onAction = { if (hasRecipes) byName = !byName else hideThen(onAddRecipe) },
            ) {
                // Before there is a recipe to choose, a dish is planned by its name.
                AnimatedContent(
                    targetState = byName || !hasRecipes,
                    transitionSpec = {
                        fadeIn(Motion.state()) togetherWith fadeOut(Motion.state()) using
                            SizeTransform(clip = false) { _, _ -> Motion.state() }
                    },
                    label = "addMealMode",
                ) { named ->
                    if (named) {
                        NoteForm(
                            title = title,
                            onTitleChange = { title = it },
                            note = note,
                            onNoteChange = { note = it },
                            onPlan = { hideThen { onAdd(meal, null, title, note) } },
                        )
                    } else {
                        RecipePicker(search, onSearch, onPick = { recipe -> hideThen { onAdd(meal, recipe, "", "") } })
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipePicker(search: PlanSearchState, onSearch: (String) -> Unit, onPick: (RecipeSummary) -> Unit) {
    val list = rememberSearchResults(search.query)
    Column {
        SearchField(search.query, onSearch, Modifier.padding(horizontal = PageMargin))
        SmallNote(stringResource(R.string.plan_tap_recipe), Modifier.padding(top = Space.s8))
        when {
            search.results == null -> {
                Column(
                    Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
                    verticalArrangement = Arrangement.spacedBy(Space.s12),
                ) {
                    repeat(3) { SkeletonRow() }
                }
            }

            search.results.isEmpty() -> {
                SmallNote(stringResource(R.string.plan_search_empty), Modifier.padding(top = Space.s16))
            }

            else -> {
                LazyColumn(
                    state = list,
                    contentPadding = PaddingValues(start = PageMargin, end = PageMargin, top = Space.s16),
                    verticalArrangement = Arrangement.spacedBy(Space.s12),
                    modifier = Modifier.fillMaxWidth().heightIn(max = ResultsMaxHeight),
                ) {
                    items(search.results) { recipe -> RecipeRow(recipe, onClick = { onPick(recipe) }) }
                }
            }
        }
    }
}

private val ResultsMaxHeight = 460.dp

@Composable
private fun NoteForm(
    title: String,
    onTitleChange: (String) -> Unit,
    note: String,
    onNoteChange: (String) -> Unit,
    onPlan: () -> Unit,
) {
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { titleFocus.requestFocus() }
    Column(Modifier.padding(horizontal = PageMargin)) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.s12)) {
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
        PrimaryButton(
            text = stringResource(R.string.action_plan),
            onClick = onPlan,
            enabled = title.isNotBlank(),
            modifier = Modifier.padding(top = Space.s24).fillMaxWidth(),
        )
    }
}
