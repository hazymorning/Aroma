package app.aroma.feature.shopping

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aroma.R
import app.aroma.ui.components.AddField
import app.aroma.ui.components.BarGap
import app.aroma.ui.components.LocalBottomBarInset
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.barLift
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.theme.LocalWindowLayout
import app.aroma.ui.theme.Space

/** What is being typed into the field for a new item. */
@Stable
internal class NewItemState(text: MutableState<String>) {
    var text by text
    val focus = FocusRequester()

    var asked by mutableIntStateOf(0)
        private set

    /** Opens the keyboard for the field. Going back to the page never does. */
    fun ask() {
        asked++
    }
}

@Composable
internal fun rememberNewItemState(): NewItemState {
    val text = rememberSaveable { mutableStateOf("") }
    return remember { NewItemState(text) }
}

@Composable
internal fun FocusNewItem(newItem: NewItemState, isLoading: Boolean) {
    LaunchedEffect(newItem.asked, isLoading) {
        if (newItem.asked > 0 && !isLoading) newItem.focus.requestWhenAttached()
    }
}

/** From the lower edge of the window to the field, which stays above the tabs until the keyboard takes it along. */
@Composable
internal fun newItemLift(): Dp {
    val tabs = LocalBottomBarInset.current + BarGap
    val rest = if (LocalWindowLayout.current.tabsAtSide) maxOf(tabs, barLift()) else tabs
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val lift by remember(rest, keyboard, density) {
        derivedStateOf { maxOf(Space.s8, rest - with(density) { keyboard.getBottom(this).toDp() }) }
    }
    return lift
}

/** The field for a new item floats above the tabs. While something is open, the way into the shop stands in it. */
@Composable
internal fun NewItemBar(newItem: NewItemState, onAdd: (String) -> Unit, onGoShopping: (() -> Unit)?, modifier: Modifier = Modifier) {
    AddField(
        value = newItem.text,
        onValueChange = { newItem.text = it },
        placeholder = stringResource(R.string.shopping_field),
        onAdd = {
            if (newItem.text.isNotBlank()) {
                onAdd(newItem.text)
                newItem.text = ""
            }
        },
        addLabel = stringResource(R.string.action_add),
        focusRequester = newItem.focus,
        modifier = modifier,
        glass = true,
        trailing =
            onGoShopping?.let { go ->
                { PrimaryButton(stringResource(R.string.shopping_go), go, icon = R.drawable.ic_basket, compact = true) }
            },
    )
}

internal val NewItemHeight = 58.dp
