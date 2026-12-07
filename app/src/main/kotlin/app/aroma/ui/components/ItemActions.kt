package app.aroma.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntRect
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Space

/** One of an item's actions, a row of its menu or its sheet. */
@Immutable
class ItemAction(
    @param:DrawableRes val icon: Int,
    val label: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * An item's [actions], each run after [onDismiss] closes them. In a wider window they stand beside the item, at its
 * [anchor] bounds in the window, in a menu that stays composed so it can fade out; otherwise they show on a sheet
 * under the item's [title] and [meta].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemActions(
    open: Boolean,
    title: String,
    anchor: IntRect?,
    actions: List<ItemAction>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    meta: (@Composable () -> Unit)? = null,
) {
    if (LocalWindowLayout.current.anchoredMenus && anchor != null) {
        AromaDropdownMenu(expanded = open, onDismiss = onDismiss, modifier = modifier, anchor = anchor) {
            actions.forEach { action ->
                AromaMenuItem(
                    action.label,
                    action.icon,
                    {
                        onDismiss()
                        action.onClick()
                    },
                    destructive = action.destructive,
                )
            }
        }
    } else if (open) {
        val sheetState = rememberFullSheetState()
        val scope = rememberCoroutineScope()
        AromaBottomSheet(
            onDismiss = onDismiss,
            title = title,
            modifier = modifier,
            sheetState = sheetState,
            titleStyle = AromaTheme.type.cardTitle,
            meta = meta,
        ) {
            Column(Modifier.padding(bottom = Space.s16)) {
                actions.forEach { action ->
                    SheetAction(
                        action.icon,
                        action.label,
                        onClick = {
                            scope.hideThen(sheetState) {
                                onDismiss()
                                action.onClick()
                            }
                        },
                        destructive = action.destructive,
                    )
                }
            }
        }
    }
}
