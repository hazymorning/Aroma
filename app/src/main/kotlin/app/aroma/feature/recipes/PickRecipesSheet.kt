package app.aroma.feature.recipes

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CheckCircle
import app.aroma.ui.components.DishThumbnail
import app.aroma.ui.components.NothingFound
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.Text
import app.aroma.ui.components.checks
import app.aroma.ui.components.goneBelowHead
import app.aroma.ui.components.keyboardCrowds
import app.aroma.ui.components.rememberSearchResults
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

@Composable
internal fun PickRecipesSheet(
    state: PickRecipesUiState,
    onSearch: (String) -> Unit,
    onToggle: (PickChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = state.title ?: stringResource(R.string.home_kind_pinned),
        meta = { if (!keyboardCrowds()) Text(stringResource(R.string.cookbook_add_recipes), style = AromaTheme.type.bodySmall) },
    ) { hideThen ->
        val crowded = keyboardCrowds()
        SearchField(
            value = state.query,
            onValueChange = onSearch,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = if (crowded) 0.dp else Space.s16),
        )
        if (state.choices?.isEmpty() == true) NothingFound(stringResource(R.string.plan_search_empty))
        val results = rememberSearchResults(state.query)
        LazyColumn(
            state = results,
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().goneBelowHead(results::scrolledBeneath),
            contentPadding = PaddingValues(top = Space.s8),
        ) {
            itemsIndexed(state.choices.orEmpty()) { index, choice ->
                if (index > 0) Separator()
                RecipeRow(
                    title = choice.recipe.name,
                    onClick = null,
                    trailing = { CheckCircle(choice.held) },
                    modifier =
                        Modifier
                            .checks(choice.held, enabled = choice.toggle != null) { onToggle(choice) }
                            .padding(horizontal = PageMargin, vertical = Space.s12),
                ) { DishThumbnail(choice.recipe.photo, choice.recipe.name, it) }
            }
        }
        if (!crowded) {
            SheetFooter(more = results::canScrollForward) {
                SheetButton(stringResource(R.string.action_done), onClick = { hideThen(onDismiss) })
            }
        }
    }
}
