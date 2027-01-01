package app.aroma.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.CollectionChoice
import app.aroma.ui.components.CollectionsSheet

@Composable
internal fun PinSheet(
    recipeId: String,
    dish: String,
    lists: List<PinnedList>?,
    onToggle: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    CollectionsSheet(
        title = stringResource(R.string.recipe_pin),
        dish = dish,
        hint = stringResource(R.string.recipe_pin_hint),
        choices =
            lists?.map { (list, count) ->
                CollectionChoice(
                    id = list.id,
                    name = list.shownTitle(),
                    description = pluralStringResource(R.plurals.recipe_count, count, count),
                    holdsRecipe = recipeId in list.arranged,
                    onToggle = { onToggle(list.id) },
                )
            },
        first = stringResource(R.string.home_lists_none),
        newLabel = stringResource(R.string.shopping_create_list),
        confirmLabel = stringResource(R.string.home_list_pin),
        onCreate = {
            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            onCreate(it)
        },
        onDismiss = onDismiss,
    )
}
