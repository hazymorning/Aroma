package app.aroma.feature.shopping

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.aroma.R
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingSection
import app.aroma.core.model.shoppingAisles
import app.aroma.ui.components.AisleHead
import app.aroma.ui.components.AromaSnackbarHost
import app.aroma.ui.components.BarTitle
import app.aroma.ui.components.BottomActionBar
import app.aroma.ui.components.EmptyPage
import app.aroma.ui.components.GlassPage
import app.aroma.ui.components.ItemRow
import app.aroma.ui.components.ItemSize
import app.aroma.ui.components.ListPicture
import app.aroma.ui.components.ModeHead
import app.aroma.ui.components.PrimaryButton
import app.aroma.ui.components.ProgressLine
import app.aroma.ui.components.RollingText
import app.aroma.ui.components.Text
import app.aroma.ui.components.actionBarInset
import app.aroma.ui.components.announcesChanges
import app.aroma.ui.components.headGround
import app.aroma.ui.components.lineAbove
import app.aroma.ui.components.navigationInset
import app.aroma.ui.components.pageColumn
import app.aroma.ui.components.pageTop
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.EndSpace
import app.aroma.ui.theme.LocalWindowLayout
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
    val missing = items.count { !it.checked }
    val finished = items.isNotEmpty() && missing == 0
    val navigation = navigationInset()
    GlassPage(
        bars = {
            AnimatedVisibility(
                visible = finished,
                enter = fadeIn(Motion.edge()),
                exit = fadeOut(Motion.edge()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                BottomActionBar(
                    primary = { width ->
                        PrimaryButton(stringResource(R.string.action_done), onClick = onClose, modifier = width, tall = true)
                    },
                )
            }
            AromaSnackbarHost(
                snackbar,
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (finished) actionBarInset(tall = true) + Space.s8 else navigation + Space.s16),
            )
        },
        modifier = Modifier.keepScreenOn(),
        foot = if (finished) actionBarInset(tall = true) else navigation,
    ) {
        Column(Modifier.fillMaxSize()) {
            BasketHead(name = list?.name.orEmpty(), missing = missing, total = items.size, onClose = onClose)
            LazyColumn(
                contentPadding = PaddingValues(bottom = (if (finished) actionBarInset(tall = true) else navigation) + EndSpace),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            ) {
                if (list != null && items.isEmpty()) {
                    item(key = "empty") {
                        val words = if (list.items.isEmpty()) R.string.shopping_empty_title else R.string.shopping_all_in_basket
                        EmptyPage(stringResource(words), Modifier.pageColumn(), picture = { ListPicture(done = list.items.isNotEmpty()) })
                    }
                }
                val aisled = aisles.size > 1 || aisles.any { it.aisle != null }
                aisles.forEach { aisle(it, named = aisled, onToggle) }
            }
        }
    }
}

/** How many things are still missing, large enough to read at arm's length. A low window has it in place of the name of the list. */
@Composable
private fun BasketHead(name: String, missing: Int, total: Int, onClose: () -> Unit) {
    val type = AromaTheme.type
    val low = LocalWindowLayout.current.shortHeight
    Column(
        Modifier
            .zIndex(1f)
            .fillMaxWidth()
            .headGround(AromaTheme.colors.background)
            .windowInsetsPadding(WindowInsets.pageTop)
            .wrapContentWidth()
            .pageColumn(),
    ) {
        ModeHead(stringResource(R.string.shopping_mode_off), onClose) {
            if (low && total > 0) {
                Missing(missing, figure = type.day, words = type.strong, all = type.cardTitle, Modifier.weight(1f))
            } else {
                BarTitle(name, Modifier.weight(1f))
            }
        }
        if (total == 0) return@Column
        if (!low) {
            Box(Modifier.heightIn(min = CountHeight).padding(horizontal = PageMargin), contentAlignment = Alignment.CenterStart) {
                Missing(missing, figure = type.numeralLarge, words = type.numeral, all = type.display)
            }
        }
        val filled by animateFloatAsState(1f - missing / total.toFloat(), Motion.state(), label = "basketBar")
        ProgressLine({ filled }, Modifier.fillMaxWidth().padding(horizontal = PageMargin).padding(bottom = Space.s4))
    }
}

/** "5 fehlen noch", or that everything is in the basket. */
@Composable
private fun Missing(
    count: Int,
    figure: TextStyle,
    words: TextStyle,
    all: TextStyle,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = count == 0,
        transitionSpec = { fadeIn(Motion.edge()) togetherWith fadeOut(Motion.edge()) },
        contentAlignment = Alignment.CenterStart,
        label = "basket",
        modifier = modifier.announcesChanges(),
    ) { nothing ->
        if (nothing) {
            Text(stringResource(R.string.shopping_all_in_basket), style = all)
        } else {
            Row {
                RollingText(count.toString(), style = figure, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(Space.s12))
                Text(
                    text = pluralStringResource(R.plurals.shopping_missing, count),
                    style = words,
                    color = AromaTheme.colors.inkSecondary,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
    }
}

private val CountHeight = 84.dp

private fun LazyListScope.aisle(section: ShoppingSection, named: Boolean, onToggle: (ShoppingItem) -> Unit) {
    if (named) {
        stickyHeader(key = "aisle-${section.aisle?.id}", contentType = "aisle") {
            AisleHead(
                name = section.aisle?.name ?: stringResource(R.string.shopping_other),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .headGround(AromaTheme.colors.background)
                        .wrapContentWidth()
                        .pageColumn(),
            )
        }
    }
    itemsIndexed(section.items, key = { _, item -> item.id }, contentType = { _, _ -> "item" }) { index, item ->
        Box(Modifier.pageColumn().lineAbove(index > 0, start = ItemSize.Large.words)) {
            ItemRow(item = item, onToggle = { onToggle(item) }, size = ItemSize.Large)
        }
    }
}
