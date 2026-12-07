package app.aroma.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.data.attempt
import app.aroma.ui.navigation.LaunchRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.time.Duration.Companion.seconds

internal sealed interface ShoppingState {
    data object Loading : ShoppingState

    data object NoLists : ShoppingState

    data class Ready(val list: ShoppingList) : ShoppingState
}

/** Unset means the widget follows the list open in the app. */
internal val ChosenList = stringPreferencesKey("list")

/** A list's open items by aisle, checked off in place. */
class ShoppingWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    /** The exact size, as the list's name is set to its width. */
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(ShoppingLayout.sizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.appContainer
        val chosen = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[ChosenList]
        val firstLook = container.widgetLooks.first()
        val firstState = shoppingStates(container, chosen).firstShown(ShoppingState.Loading)
        provideContent {
            val look by container.widgetLooks.collectAsState(firstLook)
            val chosenNow = currentState(ChosenList)
            val state by remember(chosenNow) { shoppingStates(container, chosenNow) }.collectAsState(firstState)
            // Checked items keep their place, struck through, until checking pauses for LINGER.
            var lingering by remember { mutableStateOf(emptySet<String>()) }
            LaunchedEffect(lingering) {
                if (lingering.isEmpty()) return@LaunchedEffect
                delay(LINGER)
                lingering = emptySet()
            }
            WidgetTheme(look) {
                ShoppingContent(
                    state = state,
                    lingering = lingering,
                    onToggle = { item ->
                        lingering = if (item.checked) lingering - item.id else lingering + item.id
                        // App scope, so the change is saved even if the widget's session ends.
                        container.scope.launch { attempt { container.shopping.toggle(item.listId, item.id) } }
                    },
                )
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val look = context.appContainer.widgetLooks.first()
        provideContent {
            WidgetTheme(look) {
                ShoppingContent(
                    ShoppingState.Ready(previewShoppingList(LocalContext.current)),
                    lingering = emptySet(),
                    onToggle = {},
                )
            }
        }
    }
}

class ShoppingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShoppingWidget()
}

/** Points each widget's chosen list at its new id after 1.1's Mealie lists were brought over. */
internal suspend fun moveChosenLists(context: Context, moved: Map<String, String>) {
    for (id in GlanceAppWidgetManager(context).getGlanceIds(ShoppingWidget::class.java)) {
        updateAppWidgetState(context, id) { state -> state[ChosenList]?.let(moved::get)?.let { state[ChosenList] = it } }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun shoppingStates(container: AppContainer, chosen: String?): Flow<ShoppingState> =
    combine(container.shopping.lists(), container.settings.settings.map { it.lastShoppingList }) { lists, openInApp ->
        pickList(lists, chosen, openInApp)?.id
    }.distinctUntilChanged()
        .flatMapLatest { listId ->
            if (listId == null) {
                flowOf(ShoppingState.NoLists)
            } else {
                container.shopping.list(listId).map { list -> list?.let(ShoppingState::Ready) ?: ShoppingState.NoLists }
            }
        }

@Composable
internal fun ShoppingContent(state: ShoppingState, lingering: Set<String>, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val openApp = actionStartActivity(LaunchRequest.Shopping().intent(context))
    when (state) {
        ShoppingState.Loading -> {
            WidgetSurface { LoadingOutline() }
        }

        ShoppingState.NoLists -> {
            WidgetMessage(
                icon = R.drawable.ic_basket,
                title = context.getString(R.string.widget_no_lists_title),
                onClick = openApp,
                body = context.getString(R.string.widget_no_lists_message),
            )
        }

        is ShoppingState.Ready -> {
            val list = state.list
            val openList = actionStartActivity(LaunchRequest.Shopping(list.id).intent(context))
            val addToList = actionStartActivity(LaunchRequest.Shopping(list.id, add = true).intent(context))
            when (ShoppingLayout.at(LocalSize.current)) {
                ShoppingLayout.Count -> Count(list, openList)
                ShoppingLayout.Bar -> Bar(list, openList, addToList)
                ShoppingLayout.List -> Items(list, lingering, aisles = false, openList, addToList, onToggle)
                ShoppingLayout.Aisles -> Items(list, lingering, aisles = true, openList, addToList, onToggle)
            }
        }
    }
}

/** The open items in the serif, as large as the cell allows; a tick once all are in the basket. */
@Composable
private fun Count(list: ShoppingList, openList: Action) {
    val context = LocalContext.current
    val left = list.items.count { !it.checked }
    val description = context.resources.getQuantityString(R.plurals.widget_items_left_on, left, left, list.name)
    WidgetSurface(GlanceModifier.clickable(openList).semantics { contentDescription = description }) {
        Column(
            GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (left == 0) {
                Glyph(R.drawable.ic_done_all, WidgetColors.primary)
            } else {
                Glyph(R.drawable.ic_basket, WidgetColors.onSurfaceVariant, size = 20.dp)
                Spacer(GlanceModifier.height(4.dp))
                SerifText(
                    NumberFormat.getInstance(context.resources.configuration.locales[0]).format(left),
                    Serif.Numeral,
                    LocalSize.current.width,
                    centred = true,
                )
            }
        }
    }
}

/** The header alone, centred. */
@Composable
private fun Bar(list: ShoppingList, openList: Action, addToList: Action) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Header(list, openList, addToList)
        }
    }
}

@Composable
private fun Items(
    list: ShoppingList,
    lingering: Set<String>,
    aisles: Boolean,
    openList: Action,
    addToList: Action,
    onToggle: (ShoppingItem) -> Unit,
) {
    val context = LocalContext.current
    val rows = shoppingRows(list, lingering).filter { aisles || it is ShoppingRow.Item }
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            Header(list, openList, addToList, GlanceModifier.padding(top = HeaderTop))
            if (list.items.any { it.checked }) BasketBar(list)
            when {
                rows.isNotEmpty() -> {
                    LazyColumn(GlanceModifier.defaultWeight().padding(horizontal = WidgetPadding - ROW_INSET)) {
                        items(rows, itemId = { it.id }) { row ->
                            when (row) {
                                is ShoppingRow.Heading -> AisleName(row.aisle)
                                is ShoppingRow.Item -> ItemRow(row.item, onToggle)
                            }
                        }
                        item { Spacer(GlanceModifier.height(ROW_INSET * 2)) }
                    }
                }

                list.items.isEmpty() -> {
                    ListMessage(R.drawable.ic_basket, context.getString(R.string.widget_list_empty), GlanceModifier.defaultWeight())
                }

                else -> {
                    ListMessage(R.drawable.ic_done_all, context.getString(R.string.widget_list_done), GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

/** The list's name, how far the shopping has come, and the way to add to it. */
@Composable
private fun Header(list: ShoppingList, openList: Action, addToList: Action, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    WidgetHeader(
        title = list.name,
        onClick = openList,
        modifier = modifier,
        subtitles = basketLines(list),
        action = { AddButton(context.getString(R.string.widget_add_item), addToList) },
    )
}

/**
 * Items left until the first is checked; from then on, as shopping mode counts them, how many are in the basket,
 * in full and in short.
 */
@Composable
@ReadOnlyComposable
private fun basketLines(list: ShoppingList): List<String> {
    val resources = LocalContext.current.resources
    val total = list.items.size
    val inBasket = list.items.count { it.checked }
    return when {
        total == 0 -> emptyList()
        inBasket == 0 -> listOf(resources.getQuantityString(R.plurals.widget_items_left, total, total))
        else -> listOf(R.string.shopping_in_basket, R.string.widget_in_basket_short).map { resources.getString(it, inBasket, total) }
    }
}

/** Shopping mode's bar: the share of the list in the basket, in sage on a pressed track. */
@Composable
private fun BasketBar(list: ShoppingList) {
    val width = LocalSize.current.width - WidgetPadding * 2
    val share = list.items.count { it.checked } / list.items.size.toFloat()
    Box(GlanceModifier.padding(start = WidgetPadding, end = WidgetPadding, top = 4.dp, bottom = 8.dp)) {
        Box(GlanceModifier.width(width).height(BASKET_BAR).fill(WidgetColors.pressed, R.drawable.widget_line)) {
            Box(GlanceModifier.width(width * share).height(BASKET_BAR).fill(WidgetColors.primary, R.drawable.widget_line)) {}
        }
    }
}

/** An empty or finished list: its glyph over a line in the serif, centred where the items would be. */
@Composable
private fun ListMessage(
    @DrawableRes icon: Int,
    text: String,
    modifier: GlanceModifier = GlanceModifier,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = WidgetPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, WidgetColors.onSurfaceVariant)
        Spacer(GlanceModifier.height(8.dp))
        SerifText(text, Serif.CardTitle, LocalSize.current.width - WidgetPadding * 2, maxLines = 2, centred = true)
    }
}

@Composable
private fun AisleName(aisle: Aisle?) {
    Text(
        text = aisle?.name ?: LocalContext.current.getString(R.string.widget_aisle_other),
        style = WidgetType.label.copy(color = WidgetColors.onSurfaceVariant),
        maxLines = 2,
        modifier = GlanceModifier.fillMaxWidth().padding(start = ROW_INSET, end = ROW_INSET, top = 16.dp, bottom = 2.dp),
    )
}

/** Checked items only show while they linger, struck through. */
@Composable
private fun ItemRow(item: ShoppingItem, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val text = item.text(context.resources.configuration.locales[0])
    val description = context.getString(if (item.checked) R.string.widget_item_checked else R.string.widget_item_open, text)
    Row(
        GlanceModifier
            .fillMaxWidth()
            .clickable { onToggle(item) }
            .semantics { contentDescription = description }
            .padding(horizontal = ROW_INSET, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Check(item.checked)
        Spacer(GlanceModifier.width(12.dp))
        Text(
            text = text,
            style =
                if (item.checked) {
                    WidgetType.body.copy(color = WidgetColors.onSurfaceVariant, textDecoration = TextDecoration.LineThrough)
                } else {
                    WidgetType.body
                },
            maxLines = 2,
        )
    }
}

/** Time after the last check before checked items leave, so a slip can be undone in place. */
private val LINGER = 3.seconds

/** Lets a row's press highlight reach past the edge of its check and words. */
private val ROW_INSET = 4.dp

private val BASKET_BAR = 3.dp
