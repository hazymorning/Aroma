package app.aroma.feature.recipes

import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import app.aroma.R
import app.aroma.core.format.SEPARATOR
import app.aroma.core.model.RecipeSummary
import app.aroma.ui.components.BackButton
import app.aroma.ui.components.CardPage
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.IconButton
import app.aroma.ui.components.IconButtonPlace
import app.aroma.ui.components.LargeHeader
import app.aroma.ui.components.Subtitle
import app.aroma.ui.components.Text
import app.aroma.ui.components.TopBar
import app.aroma.ui.components.deletedRes
import app.aroma.ui.components.noCards
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.recipeCards
import app.aroma.ui.components.recipeGridSkeletons
import app.aroma.ui.components.rememberHeaderState
import app.aroma.ui.components.scrolledBeneath
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.HeaderGap
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.PageMaxWidth
import app.aroma.ui.theme.Space

@Keep
enum class CollectionKind { Cookbook, Meal, Saved, Section }

data class CollectionActions(
    /** Null beside the collections, which stay in view. */
    val onBack: (() -> Unit)? = {},
    val onOpenRecipe: (RecipeSummary) -> Unit = {},
    val onRecipeMenu: (RecipeSummary, IntRect?) -> Unit = { _, _ -> },
    val onEdit: (() -> Unit)? = null,
    val onToggleHome: () -> Unit = {},
    val onAddRecipes: (() -> Unit)? = null,
)

/** [onHome] is null for a collection that cannot have a section on Home. */
@Composable
internal fun CollectionScreen(
    kind: CollectionKind,
    name: String,
    description: String,
    state: CollectionUiState,
    actions: CollectionActions,
    onHome: Boolean? = null,
) {
    val list = rememberLazyListState()
    val header = rememberHeaderState(list)
    val back: (@Composable () -> Unit)? = actions.onBack?.let { onBack -> { BackButton(onBack) } }
    val headActions: @Composable () -> Unit = {
        onHome?.let { shown ->
            IconButton(
                if (shown) R.drawable.ic_home_selected else R.drawable.ic_home,
                stringResource(if (shown) R.string.home_remove else R.string.home_pin),
                actions.onToggleHome,
                place = IconButtonPlace.Header,
            )
        }
        actions.onEdit?.let { edit ->
            IconButton(R.drawable.ic_edit, stringResource(R.string.cookbook_edit), edit, place = IconButtonPlace.Header)
        }
    }
    val onRefill = actions.onEdit.takeIf { state.canRefill }
    Box(Modifier.fillMaxSize()) {
        CardPage(list) { columns ->
            item(key = "header") { Header(kind, name, description, state.recipes?.size ?: 0, header, back, headActions) }
            when {
                state.recipes == null -> recipeGridSkeletons(columns)
                state.recipes.isNotEmpty() -> recipeCards(state.recipes, columns, actions.onOpenRecipe, actions.onRecipeMenu)
                state.missing != null -> noCards(state.missing.deletedRes(), R.string.cookbook_edit, onRefill)
                else -> noCards(kind.emptyRes(), R.string.cookbook_add_recipes, actions.onAddRecipes)
            }
        }
        TopBar(
            title = name,
            collapsed = header.collapsed,
            columnWidth = PageMaxWidth,
            scrolled = list::scrolledBeneath,
            navigation = back,
            actions = headActions,
        )
    }
}

@Composable
private fun Header(
    kind: CollectionKind,
    name: String,
    description: String,
    recipes: Int,
    header: HeaderState,
    back: (@Composable () -> Unit)?,
    headActions: @Composable () -> Unit,
) {
    val label = if (kind == CollectionKind.Cookbook) stringResource(R.string.collection_cookbook) else null
    val count = if (recipes > 0) pluralStringResource(R.plurals.recipe_count, recipes, recipes) else null
    val subtitle = listOfNotNull(label, count).joinToString(SEPARATOR).ifEmpty { null }
    Column(Modifier.pageColumn(PageMaxWidth).padding(bottom = HeaderGap)) {
        LargeHeader(
            title = name,
            state = header,
            navigation = back,
            actions = headActions,
            subtitle = subtitle?.let { { Subtitle(it) } },
        )
        if (description.isNotBlank()) {
            Text(
                text = description,
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.pageColumn().padding(start = PageMargin, end = PageMargin, top = Space.s12),
            )
        }
    }
}

@StringRes
private fun CollectionKind.emptyRes(): Int =
    when (this) {
        CollectionKind.Cookbook -> R.string.cookbook_empty_title
        CollectionKind.Meal -> R.string.recipes_meal_empty_title
        CollectionKind.Saved -> R.string.saved_empty_title
        CollectionKind.Section -> R.string.collection_empty
    }
