package app.aroma.feature.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.aroma.R
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.PillField
import app.aroma.ui.components.Pills
import app.aroma.ui.components.Segment
import app.aroma.ui.components.mealLabel
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** [onToggle] also gets the localized label, which names the category created for the meal. */
@Composable
fun MealChips(chosen: Set<Meal>, onToggle: (Meal, String) -> Unit, modifier: Modifier = Modifier) {
    Pills(modifier) {
        Meal.entries.forEach { meal ->
            val label = mealLabel(meal)
            Segment(text = label, selected = meal in chosen, onClick = { onToggle(meal, label) }, filled = true)
        }
    }
}

/**
 * Chips for [options] plus a field for a new organizer, which is selected at once but created only on save.
 * Meal-named organizers are left to [MealChips] so none shows twice.
 */
@Composable
fun OrganizerChips(
    options: List<Organizer>,
    selected: List<Organizer>,
    onChange: (List<Organizer>) -> Unit,
    newLabel: String,
    modifier: Modifier = Modifier,
) {
    val shown =
        remember(options, selected) {
            (options + selected.filter { chosen -> options.none(chosen::sameAs) })
                .filterNot { organizer -> Meal.entries.any { it.matches(organizer) } }
        }
    var name by rememberSaveable { mutableStateOf("") }
    val add = {
        val typed = name.trim()
        if (typed.isNotEmpty()) {
            // Typing an existing name, whatever its letter case, reuses that organizer.
            val organizer = options.firstOrNull { it.sameAs(Organizer.new(typed)) } ?: Organizer.new(typed)
            if (selected.none(organizer::sameAs)) onChange(selected + organizer)
            name = ""
        }
    }
    Column(modifier) {
        if (shown.isNotEmpty()) {
            // The field stands as far below the pills as their rows stand apart.
            Pills(Modifier.padding(bottom = Space.s12)) {
                shown.forEach { option ->
                    val isSelected = selected.any(option::sameAs)
                    Segment(
                        text = option.name,
                        selected = isSelected,
                        onClick = { onChange(if (isSelected) selected.filterNot(option::sameAs) else selected + option) },
                        filled = true,
                    )
                }
            }
        }
        PillField(
            value = name,
            onValueChange = { name = it },
            placeholder = newLabel,
            modifier = Modifier.padding(horizontal = PageMargin),
            leadingIcon = R.drawable.ic_add,
            imeAction = ImeAction.Done,
            onSubmit = add,
            capitalization = KeyboardCapitalization.Sentences,
            trailing =
                if (name.isNotBlank()) {
                    { IconButton(R.drawable.ic_check, stringResource(R.string.organizers_add, name.trim()), add) }
                } else {
                    null
                },
        )
    }
}
