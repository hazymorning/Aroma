package app.aroma.feature.recipe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Organizers
import app.aroma.core.model.with
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.MealPills
import app.aroma.ui.components.OrganizerPills
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups

/** Files a recipe. Each choice is saved at once, and a name still in its field when the sheet closes. */
@Composable
internal fun OrganizerSheet(
    dish: String,
    filed: Organizers,
    all: Organizers?,
    onFile: (Organizers) -> Unit,
    onDismiss: () -> Unit,
) {
    val categories = all?.categories.orEmpty()
    var newCategory by rememberSaveable { mutableStateOf("") }
    var newTag by rememberSaveable { mutableStateOf("") }
    AromaBottomSheet(
        onDismiss = {
            val typed = Organizers(filed.categories.with(newCategory), filed.tags.with(newTag))
            if (typed != filed) onFile(typed)
            onDismiss()
        },
        title = dish,
        eyebrow = stringResource(R.string.organizers_title),
    ) {
        SheetGroups {
            SheetGroup(stringResource(R.string.organizers_meal)) {
                MealPills(filed.meals, onToggle = { meal, label -> onFile(filed.toggle(meal, categories, label)) })
            }
            SheetGroup(stringResource(R.string.recipes_categories)) {
                OrganizerPills(
                    options = categories,
                    selected = filed.categories,
                    onChange = { onFile(filed.copy(categories = it)) },
                    typed = newCategory,
                    onType = { newCategory = it },
                    newLabel = stringResource(R.string.organizers_new_category),
                )
            }
            SheetGroup(stringResource(R.string.recipes_tags)) {
                OrganizerPills(
                    options = all?.tags.orEmpty(),
                    selected = filed.tags,
                    onChange = { onFile(filed.copy(tags = it)) },
                    typed = newTag,
                    onType = { newTag = it },
                    newLabel = stringResource(R.string.organizers_new_tag),
                )
            }
        }
    }
}
