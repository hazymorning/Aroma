package app.aroma.feature.shopping

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.AddField
import app.aroma.ui.components.HeaderState
import app.aroma.ui.components.requestWhenAttached
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** The field for a new item. Once used, it stays for the next one until "+" closes it. */
@Stable
internal class NewItemState(isOpen: MutableState<Boolean>, text: MutableState<String>) {
    var isOpen by isOpen
    var text by text
    val focus = FocusRequester()

    var asked by mutableIntStateOf(0)
        private set

    /** Opens the field with the keyboard up. Going back to the page never does. */
    fun ask() {
        isOpen = true
        asked++
    }

    fun toggle() {
        if (isOpen && text.isEmpty()) isOpen = false else ask()
    }
}

@Composable
internal fun rememberNewItemState(): NewItemState {
    val isOpen = rememberSaveable { mutableStateOf(false) }
    val text = rememberSaveable { mutableStateOf("") }
    return remember { NewItemState(isOpen, text) }
}

@Composable
internal fun FocusNewItem(newItem: NewItemState, isLoading: Boolean, list: LazyListState, header: HeaderState) {
    LaunchedEffect(newItem.asked, isLoading) {
        if (newItem.asked == 0 || isLoading) return@LaunchedEffect
        if (header.collapsed) list.scrollToItem(0)
        newItem.focus.requestWhenAttached()
    }
}

@Composable
internal fun NewItemField(newItem: NewItemState, onAdd: (String) -> Unit, modifier: Modifier = Modifier) {
    AddField(
        value = newItem.text,
        onValueChange = { newItem.text = it },
        placeholder = stringResource(R.string.shopping_add_hint),
        onAdd = {
            if (newItem.text.isNotBlank()) {
                onAdd(newItem.text)
                newItem.text = ""
            }
        },
        addLabel = stringResource(R.string.action_add),
        focusRequester = newItem.focus,
        modifier =
            modifier
                .onFocusChanged { if (it.hasFocus) newItem.isOpen = true }
                .padding(start = PageMargin, end = PageMargin, top = Space.s16),
    )
}
