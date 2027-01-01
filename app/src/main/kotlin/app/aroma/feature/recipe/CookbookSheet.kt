package app.aroma.feature.recipe

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.CookbookChoice
import app.aroma.core.model.CookbookRule
import app.aroma.core.model.Organizers
import app.aroma.ui.components.CollectionChoice
import app.aroma.ui.components.CollectionsSheet
import app.aroma.ui.components.deletedRes

/** A cookbook that Aroma cannot file into says why. */
@Composable
internal fun CookbookSheet(
    dish: String,
    choices: List<CookbookChoice>?,
    onFile: (Organizers) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    CollectionsSheet(
        title = stringResource(R.string.recipe_add_to_cookbook),
        dish = dish,
        choices =
            choices?.map { choice ->
                val reason =
                    when (choice.cookbook.rule) {
                        CookbookRule.Everything -> R.string.cookbook_holds_all
                        CookbookRule.Own -> R.string.cookbook_by_rule
                        is CookbookRule.Filed -> choice.missing?.deletedRes()
                    }
                CollectionChoice(
                    id = choice.cookbook.id,
                    name = choice.cookbook.name,
                    description =
                        listOfNotNull(reason, R.string.home_on_home.takeIf { choice.onHome })
                            .map { stringResource(it) }
                            .joinToString(SEPARATOR)
                            .ifEmpty { null },
                    holdsRecipe = choice.held,
                    onToggle = choice.change?.let { { onFile(it) } },
                )
            },
        first = stringResource(R.string.recipe_cookbook_first),
        newLabel = stringResource(R.string.cookbook_new),
        confirmLabel = stringResource(R.string.action_add),
        onCreate = onCreate,
        onDismiss = onDismiss,
    )
}
