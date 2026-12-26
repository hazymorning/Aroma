package app.aroma.feature.recipes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.AromaBottomSheet
import app.aroma.ui.components.CheckCircle
import app.aroma.ui.components.RecipeRow
import app.aroma.ui.components.SearchField
import app.aroma.ui.components.SheetButton
import app.aroma.ui.components.SheetFooter
import app.aroma.ui.components.SmallNote
import app.aroma.ui.components.Text
import app.aroma.ui.components.checks
import app.aroma.ui.components.rememberSearchResults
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
        meta = { Text(stringResource(R.string.cookbook_add_recipes), style = AromaTheme.type.bodySmall) },
    ) { hideThen ->
        SearchField(
            value = state.query,
            onValueChange = onSearch,
            modifier = Modifier.padding(horizontal = PageMargin),
        )
        if (state.choices?.isEmpty() == true) {
            SmallNote(stringResource(R.string.plan_search_empty), Modifier.padding(top = Space.s16))
        }
        LazyColumn(
            state = rememberSearchResults(state.query),
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentPadding = PaddingValues(start = PageMargin, end = PageMargin, top = Space.s16),
            verticalArrangement = Arrangement.spacedBy(Space.s12),
        ) {
            items(state.choices.orEmpty()) { choice ->
                RecipeRow(
                    title = choice.recipe.name,
                    image = choice.recipe.photo,
                    onClick = null,
                    trailing = { CheckCircle(choice.held) },
                    modifier = Modifier.checks(choice.held, enabled = choice.toggle != null) { onToggle(choice) },
                )
            }
        }
        SheetFooter {
            SheetButton(stringResource(R.string.action_done), onClick = { hideThen(onDismiss) })
        }
    }
}
