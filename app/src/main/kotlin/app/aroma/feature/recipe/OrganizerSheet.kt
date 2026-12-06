package app.aroma.feature.recipe

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.Filing
import app.aroma.core.model.Organizers
import app.aroma.feature.editor.MealChips
import app.aroma.feature.editor.OrganizerChips
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.SheetGroup
import app.aroma.ui.components.SheetGroups

/** Each choice is saved at once; [organizers] is null until loaded. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizerSheet(
    filing: Filing,
    organizers: Organizers?,
    onFile: (Filing) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val categories = organizers?.categories.orEmpty()
    AromaBottomSheet(onDismissRequest = onDismiss, title = stringResource(R.string.organizers_title), modifier = modifier) {
        SheetGroups {
            SheetGroup(stringResource(R.string.organizers_meal)) {
                MealChips(filing.meals, onToggle = { meal, label -> onFile(filing.toggle(meal, categories, label)) })
            }
            SheetGroup(stringResource(R.string.recipes_categories)) {
                OrganizerChips(
                    options = categories,
                    selected = filing.categories,
                    onChange = { onFile(filing.copy(categories = it)) },
                    newLabel = stringResource(R.string.organizers_new_category),
                )
            }
            SheetGroup(stringResource(R.string.recipes_tags)) {
                OrganizerChips(
                    options = organizers?.tags.orEmpty(),
                    selected = filing.tags,
                    onChange = { onFile(filing.copy(tags = it)) },
                    newLabel = stringResource(R.string.organizers_new_tag),
                )
            }
        }
    }
}
