package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.RowHeight
import app.aroma.ui.theme.Space

/** Without [onToggle] the rule of the cookbook decides which recipes it holds. */
class CollectionChoice(
    val id: String,
    val name: String,
    val description: String?,
    val holdsRecipe: Boolean,
    val onToggle: (() -> Unit)?,
)

/** As long as there is nothing to choose, [first] says what the first one would be good for. */
@Composable
internal fun CollectionsSheet(
    title: String,
    dish: String,
    choices: List<CollectionChoice>?,
    first: String,
    newLabel: String,
    confirmLabel: String,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    val about = if (choices?.isEmpty() == true) first else hint
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = dish,
        eyebrow = title,
        meta = about?.let { { Text(it, style = AromaTheme.type.bodySmall) } },
    ) {
        if (choices == null) {
            Loading()
        } else {
            val list = rememberLazyListState()
            LazyColumn(Modifier.goneBelowHead(list::scrolledBeneath), list, PaddingValues(bottom = Space.s16)) {
                item(key = "new") { AddRow(newLabel, onClick = { naming = true }) }
                items(choices, key = { it.id }) { choice ->
                    Separator()
                    CheckRow(choice.name, choice.holdsRecipe, choice.onToggle, description = choice.description)
                }
            }
        }
    }
    if (naming) NameDialog(newLabel, onConfirm = onCreate, onDismiss = { naming = false }, confirmLabel = confirmLabel)
}

@Composable
private fun Loading() {
    Column(Modifier.padding(start = PageMargin, end = PageMargin, bottom = Space.s16)) {
        listOf(0.5f, 0.35f, 0.6f).forEach { width ->
            Box(Modifier.fillMaxWidth().height(RowHeight.oneLine), contentAlignment = Alignment.CenterStart) {
                SkeletonLine(Modifier.fillMaxWidth(width))
            }
        }
    }
}
