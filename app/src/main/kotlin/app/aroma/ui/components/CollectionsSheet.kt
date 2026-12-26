package app.aroma.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

@Composable
internal fun CollectionsSheet(
    title: String,
    choices: List<CollectionChoice>?,
    emptyText: String,
    newLabel: String,
    confirmLabel: String,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
    hint: String? = null,
) {
    var naming by rememberSaveable { mutableStateOf(false) }
    AromaBottomSheet(
        onDismiss = onDismiss,
        title = title,
        meta = hint?.let { { Text(it, style = AromaTheme.type.bodySmall) } },
    ) {
        when {
            choices == null -> {
                Loading()
            }

            choices.isEmpty() -> {
                EmptyState(emptyText, actionLabel = newLabel, onAction = { naming = true }, modifier = Modifier.padding(bottom = Space.s16))
            }

            else -> {
                LazyColumn(contentPadding = PaddingValues(bottom = Space.s16)) {
                    items(choices, key = { it.id }) { CheckRow(it.name, it.holdsRecipe, it.onToggle, description = it.description) }
                    item(key = "new") {
                        AddRow(newLabel, onClick = { naming = true }, onSheet = true)
                    }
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
