package app.aroma.feature.shopping

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingSection
import app.aroma.core.model.shoppingAisles
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.BoxPart
import app.aroma.ui.components.EmptyState
import app.aroma.ui.components.GroupHead
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.ModeHead
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressLine
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Separator
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBoxPart
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.Motion
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space

/** One-handed in the shop: large rows, nothing to edit, and the screen stays on. */
@Composable
internal fun ShoppingModeScreen(
    state: ShoppingUiState,
    onToggle: (ShoppingItem) -> Unit,
    onClose: () -> Unit,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val list = state.list
    // Every item seen open since shopping began. It keeps its place once checked, so nothing moves under the thumb.
    var session by rememberSaveable { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(list) {
        val open = list?.items.orEmpty().filterNot { it.checked }
        session = session + open.map { it.id }
    }
    val aisles = remember(list, session) { list?.shoppingAisles(session).orEmpty() }
    val items = aisles.flatMap { it.items }
    val inBasket = items.count { it.checked }
    val finished = items.isNotEmpty() && inBasket == items.size
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.keepScreenOn().fillMaxSize().background(AromaTheme.colors.background)) {
        Column(Modifier.fillMaxSize()) {
            BasketHead(name = list?.name.orEmpty(), inBasket = inBasket, total = items.size, onClose = onClose)
            LazyColumn(
                contentPadding = PaddingValues(bottom = (if (finished) actionBarInset() else navigation) + EndSpace),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (list != null && items.isEmpty()) {
                    item(key = "empty") {
                        val words = if (list.items.isEmpty()) R.string.shopping_empty_title else R.string.shopping_all_in_basket
                        EmptyState(
                            text = stringResource(words),
                            modifier = Modifier.pageColumn().padding(top = Space.s24),
                        )
                    }
                }
                aisles.forEach { aisle(it, onToggle) }
            }
        }
        AnimatedVisibility(
            visible = finished,
            enter = fadeIn(Motion.edge()),
            exit = fadeOut(Motion.edge()),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            BottomActionBar(primary = { width -> PrimaryButton(stringResource(R.string.action_done), onClick = onClose, modifier = width) })
        }
        AromaSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (finished) actionBarInset() + Space.s8 else navigation + Space.s16),
        )
    }
}

@Composable
private fun BasketHead(name: String, inBasket: Int, total: Int, onClose: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.pageTop)
            .wrapContentWidth()
            .pageColumn(),
    ) {
        ModeHead(stringResource(R.string.shopping_mode_off), onClose) {
            Text(name, style = AromaTheme.type.barTitle, maxLines = 1, modifier = Modifier.weight(1f))
        }
        if (total > 0) {
            AnimatedContent(
                targetState = inBasket == total,
                transitionSpec = { fadeIn(Motion.edge()) togetherWith fadeOut(Motion.edge()) },
                label = "basket",
                modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s4),
            ) { all ->
                if (all) {
                    Text(stringResource(R.string.shopping_all_in_basket), style = AromaTheme.type.subtitle)
                } else {
                    RollingText(stringResource(R.string.shopping_in_basket, inBasket, total), style = AromaTheme.type.subtitle)
                }
            }
            val filled by animateFloatAsState(inBasket / total.toFloat(), Motion.state(), label = "basketBar")
            ProgressLine({ filled }, Modifier.fillMaxWidth().padding(start = PageMargin, end = PageMargin, top = Space.s12))
        }
    }
}

private fun LazyListScope.aisle(section: ShoppingSection, onToggle: (ShoppingItem) -> Unit) {
    stickyHeader(key = "aisle-${section.aisle?.id}", contentType = "aisle") {
        GroupHead(
            text = section.aisle?.name ?: stringResource(R.string.shopping_other),
            modifier =
                Modifier
                    .pageColumn()
                    .background(AromaTheme.colors.background)
                    .padding(start = PageMargin, end = PageMargin, top = Space.s24, bottom = Space.s12),
        )
    }
    itemsIndexed(section.items, key = { _, item -> item.id }, contentType = { _, _ -> "item" }) { index, item ->
        TonalBoxPart(
            part = BoxPart.of(index, section.items.size),
            modifier = Modifier.pageColumn().padding(horizontal = PageMargin),
        ) {
            if (index > 0) Separator(start = ItemSize.Large.textEdge)
            ItemRow(item = item, onToggle = { onToggle(item) }, size = ItemSize.Large)
        }
    }
}
