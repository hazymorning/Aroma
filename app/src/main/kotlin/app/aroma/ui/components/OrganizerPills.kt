package app.aroma.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Meal
import app.aroma.core.model.Organizer
import app.aroma.core.model.with
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** A recipe belongs to a meal through the category of that name, in the app's language if it is a new one. */
@Composable
internal fun MealPills(chosen: Set<Meal>, onToggle: (Meal, String) -> Unit) {
    Pills {
        Meal.CHOICES.forEach { meal ->
            val label = mealLabel(meal)
            Segment(text = label, selected = meal in chosen, onClick = { onToggle(meal, label) })
        }
    }
}

/** A new category or tag is only created when the recipe is saved. Those named after a meal show among the meals instead. */
@Composable
internal fun OrganizerPills(
    options: List<Organizer>,
    selected: List<Organizer>,
    onChange: (List<Organizer>) -> Unit,
    typed: String,
    onType: (String) -> Unit,
    newLabel: String,
) {
    val shown =
        remember(options, selected) {
            (options + selected.filter { chosen -> options.none(chosen::sameAs) })
                .filterNot { organizer -> Meal.entries.any { it.matches(organizer) } }
        }
    Column {
        if (shown.isNotEmpty()) {
            Pills(Modifier.padding(bottom = Space.s12)) {
                shown.forEach { option ->
                    val isSelected = selected.any(option::sameAs)
                    Segment(
                        text = option.name,
                        selected = isSelected,
                        onClick = { onChange(if (isSelected) selected.filterNot(option::sameAs) else selected + option) },
                    )
                }
            }
        }
        AddField(
            value = typed,
            onValueChange = onType,
            placeholder = newLabel,
            onAdd = {
                val chosen = selected.with(typed)
                if (chosen != selected) onChange(chosen)
                onType("")
            },
            addLabel = stringResource(R.string.organizers_add, typed.trim()),
            modifier = Modifier.padding(horizontal = PageMargin),
        )
    }
}
