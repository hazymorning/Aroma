package app.aroma.feature.mealplan

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.core.model.MealType
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.ChoicePills
import app.aroma.ui.components.LabeledTextField
import app.aroma.ui.components.PillField
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups
import app.aroma.ui.components.Skeleton
import app.aroma.ui.components.SkeletonLine
import app.aroma.ui.components.Text
import app.aroma.ui.components.currentLocale
import app.aroma.ui.components.hideThen
import app.aroma.ui.components.mealTypeLabel
import app.aroma.ui.components.rememberFullSheetState
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.Motion.Decelerate
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import app.aroma.ui.theme.ThumbnailSize
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMealSheet(
    date: LocalDate,
    today: LocalDate,
    search: PlanSearchState,
    onSearch: (String) -> Unit,
    onAdd: (MealType, RecipeSummary?, String, String) -> Unit,
    onAddRecipe: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var type by rememberSaveable { mutableStateOf(MealType.Dinner) }
    var noteMode by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val sheetState = rememberFullSheetState()
    val scope = rememberCoroutineScope()
    val plan = { recipe: RecipeSummary?, planTitle: String, planNote: String ->
        scope.hideThen(sheetState) { onAdd(type, recipe, planTitle, planNote) }
    }
    val locale = currentLocale()
    // The title names only the weekday, so the date tells this week's day from next week's.
    val day =
        remember(date, locale) { date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMd"), locale)) }
    // As the plan names its days: today and tomorrow by those words.
    val heading =
        when (date) {
            today -> stringResource(R.string.plan_for_today)
            today.plusDays(1) -> stringResource(R.string.plan_for_tomorrow)
            else -> stringResource(R.string.plan_for_day, date.dayOfWeek.getDisplayName(TextStyle.FULL, locale))
        }
    // Before there is a recipe to pick, a dish is planned by its name, and the way to a first recipe stands at the label.
    val byName = noteMode || !search.hasRecipes
    AromaBottomSheet(
        onDismissRequest = onDismiss,
        title = heading,
        modifier = modifier,
        sheetState = sheetState,
        meta = { Text(day, style = AromaTheme.type.bodySmall, color = AromaTheme.colors.inkSecondary) },
    ) {
        SheetGroups {
            SheetGroup(stringResource(R.string.plan_meal)) {
                ChoicePills(
                    options = MealType.entries.map { mealTypeLabel(it) },
                    selectedIndex = MealType.entries.indexOf(type),
                    onSelect = { type = MealType.entries[it] },
                )
            }
            SheetGroup(
                title = stringResource(R.string.plan_dish_title),
                actionLabel =
                    stringResource(
                        when {
                            !search.hasRecipes -> R.string.recipes_add
                            noteMode -> R.string.plan_choose_recipe
                            else -> R.string.plan_without_recipe
                        },
                    ),
                onAction = if (search.hasRecipes) ({ noteMode = !noteMode }) else onAddRecipe,
            ) {
                // SizeTransform animates the sheet's height instead of jumping.
                AnimatedContent(
                    targetState = byName,
                    transitionSpec = {
                        fadeIn(tween(Motion.STATE)) togetherWith fadeOut(tween(Motion.STATE)) using
                            SizeTransform(clip = false) { _, _ -> tween(Motion.STATE, easing = Motion.Decelerate) }
                    },
                    label = "addMealMode",
                ) { notes ->
                    if (notes) {
                        NoteForm(
                            title = title,
                            onTitleChange = { title = it },
                            note = note,
                            onNoteChange = { note = it },
                            onPlan = { plan(null, title, note) },
                        )
                    } else {
                        RecipePicker(search, onSearch, onPick = { plan(it, "", "") })
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipePicker(search: PlanSearchState, onSearch: (String) -> Unit, onPick: (RecipeSummary) -> Unit) {
    Column {
        PillField(
            value = search.query,
            onValueChange = onSearch,
            placeholder = stringResource(R.string.search_recipes_hint),
            modifier = Modifier.padding(horizontal = PageMargin),
        )
        Text(
            text = stringResource(R.string.plan_tap_recipe),
            style = AromaTheme.type.bodySmall,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s8),
        )
        when {
            search.isLoading && search.results.isEmpty() -> {
                ResultsPlaceholder()
            }

            search.results.isEmpty() -> {
                Text(
                    text = stringResource(R.string.plan_search_empty),
                    style = AromaTheme.type.bodySmall,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
                )
            }

            else -> {
                LazyColumn(
                    contentPadding = PaddingValues(start = PageMargin, end = PageMargin, top = Space.s16),
                    verticalArrangement = Arrangement.spacedBy(Space.s12),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = ResultsMaxHeight),
                ) {
                    items(search.results, key = { it.id }) { recipe ->
                        RecipeRow(recipe = recipe, onClick = { onPick(recipe) })
                    }
                }
            }
        }
    }
}

/** The search results scroll within this height, so the sheet stops growing. */
private val ResultsMaxHeight = 460.dp

/** Skeleton width of a result's name. */
private val ResultWidth = 160.dp

@Composable
private fun ResultsPlaceholder() {
    Column(
        Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s16),
        verticalArrangement = Arrangement.spacedBy(Space.s12),
    ) {
        repeat(3) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Skeleton(Modifier.size(ThumbnailSize), shape = AromaTheme.shapes.thumbnail)
                Spacer(Modifier.width(Space.s16))
                SkeletonLine(Modifier.width(ResultWidth))
            }
        }
    }
}

/**
 * A meal without a recipe: what there is, and an optional note, each asked inside its own field, as the group's label
 * already names them. Its button stands as far below the fields as a sheet's footer.
 */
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
                keyboardActions = KeyboardActions(onDone = { if (title.isNotBlank()) onPlan() }),
            )
        }
        PrimaryButton(
            text = stringResource(R.string.action_plan),
            onClick = onPlan,
            enabled = title.isNotBlank(),
            modifier =
                Modifier
                    .padding(top = Space.s24)
                    .fillMaxWidth(),
        )
    }
}
