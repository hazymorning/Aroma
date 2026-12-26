package app.aroma.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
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
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import app.aroma.AppContainer
import app.aroma.LaunchRequest
import app.aroma.R
import app.aroma.appContainer
import app.aroma.core.format.IngredientFormatter
import app.aroma.core.format.NARROW_NO_BREAK_SPACE
import app.aroma.core.model.Aisle
import app.aroma.core.model.ShoppingItem
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.pick
import app.aroma.core.model.shoppingAisles
import app.aroma.data.attempt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.text.NumberFormat
import kotlin.time.Duration.Companion.seconds

/** Unset, the widget follows the list open in the app. */
internal val ChosenList = stringPreferencesKey("list")

/** A list's open items by aisle, checked off in place. */
class ShoppingWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(ShoppingLayout.smallestSizes)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = context.appContainer
        val chosen = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[ChosenList]
        val first = container.shownList(chosen).first()
        provideThemedContent(context) {
            val chosenNow = currentState(ChosenList)
            val list by remember(chosenNow) { container.shownList(chosenNow) }.collectAsState(first)
            var lingering by remember { mutableStateOf(emptySet<String>()) }
            LaunchedEffect(lingering) {
                delay(LINGER)
                lingering = emptySet()
            }
            ShoppingContent(list, lingering) { item ->
                lingering = if (item.checked) lingering - item.id else lingering + item.id
                container.scope.launch { attempt { container.shopping.toggle(item.listId, item.id) } }
            }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideThemedPreview(context) { ShoppingContent(previewShoppingList(LocalContext.current), lingering = emptySet(), onToggle = {}) }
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
private fun AppContainer.shownList(chosen: String?): Flow<ShoppingList?> =
    combine(shopping.lists(), settings.settings) { lists, app -> lists.pick(chosen, app.lastShoppingList)?.id }
        .distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(null) else shopping.list(id) }

private enum class ShoppingLayout {
    /** One cell. */
    Count,

    /** Too low for the items. */
    Bar,
    Items,

    /** From three rows on. */
    Aisles,
    ;

    companion object {
        private val ItemsHeight = 150.dp

        val smallestSizes: Set<DpSize> =
            setOf(
                DpSize(WidgetSizes.Smallest, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Smallest),
                DpSize(WidgetSizes.Narrow, ItemsHeight),
                DpSize(WidgetSizes.Narrow, WidgetSizes.Tall),
            )

        fun at(size: DpSize): ShoppingLayout =
            when {
                size.width < WidgetSizes.Narrow -> Count
                size.height < ItemsHeight -> Bar
                size.height < WidgetSizes.Tall -> Items
                else -> Aisles
            }
    }
}

@Composable
internal fun ShoppingContent(list: ShoppingList?, lingering: Set<String>, onToggle: (ShoppingItem) -> Unit) {
    val layout = ShoppingLayout.at(LocalSize.current)
    when {
        list == null -> NoList()
        layout == ShoppingLayout.Count -> Count(list)
        layout == ShoppingLayout.Bar -> Bar(list)
        else -> Items(list, lingering, aisles = layout == ShoppingLayout.Aisles, onToggle)
    }
}

@Composable
private fun NoList() {
    val context = LocalContext.current
    WidgetMessage(
        icon = R.drawable.ic_basket,
        title = context.getString(R.string.widget_no_lists_title),
        onClick = openShopping(),
        body = context.getString(R.string.widget_no_lists_message),
    )
}

@Composable
private fun Count(list: ShoppingList) {
    val context = LocalContext.current
    val left = list.items.size - list.inBasket
    val description = context.resources.getQuantityString(R.plurals.widget_items_left_on, left, left, list.name)
    WidgetSurface(GlanceModifier.clickable(openShopping(list.id)).semantics { contentDescription = description }) {
        Column(
            GlanceModifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (left == 0) {
                WidgetGlyph(R.drawable.ic_done_all, GlanceTheme.colors.primary)
            } else {
                WidgetGlyph(R.drawable.ic_basket, size = 20.dp)
                Spacer(GlanceModifier.height(4.dp))
                SerifText(
                    NumberFormat.getInstance(context.locale).format(left),
                    Serif.Numeral,
                    LocalSize.current.width,
                    centred = true,
                )
            }
        }
    }
}

@Composable
private fun Bar(list: ShoppingList) {
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) { Header(list) }
    }
}

@Composable
private fun Items(list: ShoppingList, lingering: Set<String>, aisles: Boolean, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val sections = list.shoppingAisles(lingering)
    WidgetSurface {
        Column(GlanceModifier.fillMaxSize()) {
            Header(list, GlanceModifier.padding(top = WidgetHeaderTop))
            if (list.inBasket > 0) BasketBar(list)
            if (sections.isNotEmpty()) {
                LazyColumn(GlanceModifier.defaultWeight().padding(horizontal = WidgetPadding - RowInset)) {
                    sections.forEach { section ->
                        if (aisles) item(rowId("aisle:${section.aisle?.id}")) { AisleName(section.aisle) }
                        items(section.items, itemId = { rowId(it.id) }) { ItemRow(it, onToggle) }
                    }
                    item { Spacer(GlanceModifier.height(RowInset * 2)) }
                }
            } else {
                val done = list.items.isNotEmpty()
                MessageColumn(
                    if (done) R.drawable.ic_done_all else R.drawable.ic_basket,
                    context.getString(if (done) R.string.shopping_done_title else R.string.shopping_empty_title),
                    GlanceModifier.defaultWeight(),
                )
            }
        }
    }
}

private fun rowId(key: String): Long = key.hashCode().toLong()

@Composable
private fun Header(list: ShoppingList, modifier: GlanceModifier = GlanceModifier) {
    WidgetHeader(
        title = list.name,
        subtitles = basketLines(list),
        onClick = openShopping(list.id),
        modifier = modifier,
        action = { AddButton(list) },
    )
}

@Composable
private fun AddButton(list: ShoppingList) {
    val description = LocalContext.current.getString(R.string.widget_add_item)
    Box(
        GlanceModifier
            .size(TargetSize)
            .clickable(openShopping(list.id, add = true), rippleOverride = R.drawable.widget_ripple_header)
            .semantics { contentDescription = description }
            .padding(end = WidgetPadding),
        contentAlignment = Alignment.CenterEnd,
    ) {
        WidgetGlyph(R.drawable.ic_add, GlanceTheme.colors.onSurface)
    }
}

@Composable
@ReadOnlyComposable
private fun basketLines(list: ShoppingList): List<String> {
    val resources = LocalContext.current.resources
    val total = list.items.size
    return when {
        total == 0 -> emptyList()
        list.inBasket == 0 -> listOf(resources.getQuantityString(R.plurals.widget_items_left, total, total))
        else -> listOf(R.string.shopping_in_basket, R.string.widget_in_basket_short).map { resources.getString(it, list.inBasket, total) }
    }
}

@Composable
private fun BasketBar(list: ShoppingList) {
    val width = LocalSize.current.width - WidgetPadding * 2
    val share = list.inBasket / list.items.size.toFloat()
    val track = GlanceModifier.height(3.dp).fill(GlanceTheme.colors.secondaryContainer, R.drawable.widget_line)
    val bar = GlanceModifier.height(3.dp).fill(GlanceTheme.colors.primary, R.drawable.widget_line)
    Box(GlanceModifier.padding(start = WidgetPadding, end = WidgetPadding, top = 4.dp, bottom = 8.dp)) {
        Box(track.width(width)) { Spacer(bar.width(width * share)) }
    }
}

@Composable
private fun AisleName(aisle: Aisle?) {
    Text(
        text = aisle?.name ?: LocalContext.current.getString(R.string.shopping_other),
        style = WidgetType.label,
        maxLines = 2,
        modifier = GlanceModifier.fillMaxWidth().padding(start = RowInset, end = RowInset, top = 16.dp, bottom = 2.dp),
    )
}

@Composable
private fun ItemRow(item: ShoppingItem, onToggle: (ShoppingItem) -> Unit) {
    val context = LocalContext.current
    val text = IngredientFormatter.format(item, context.locale).readable(NARROW_NO_BREAK_SPACE)
    val description = context.getString(if (item.checked) R.string.widget_item_checked else R.string.widget_item_open, text)
    Row(
        GlanceModifier
            .fillMaxWidth()
            .clickable { onToggle(item) }
            .semantics { contentDescription = description }
            .padding(horizontal = RowInset, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Check(item.checked)
        Spacer(GlanceModifier.width(12.dp))
        Text(
            text,
            style = if (item.checked) WidgetType.small.copy(textDecoration = TextDecoration.LineThrough) else WidgetType.body,
            maxLines = 2,
        )
    }
}

@Composable
private fun Check(checked: Boolean) {
    val colors = GlanceTheme.colors
    if (checked) {
        val disc = GlanceModifier.size(GlyphSize).fill(colors.primary, R.drawable.widget_circle)
        CentredGlyph(R.drawable.widget_check_mark, disc, colors.onPrimary)
    } else {
        WidgetGlyph(R.drawable.widget_check_off, colors.outline)
    }
}

@Composable
@ReadOnlyComposable
private fun openShopping(listId: String? = null, add: Boolean = false): Action =
    actionStartActivity(LaunchRequest.Shopping(listId, add).intent(LocalContext.current))

private val ShoppingList.inBasket: Int get() = items.count { it.checked }

/** Checked items stay in place, struck through, until this long after the last tap, so a slip can be undone at once. */
private val LINGER = 3.seconds

private val RowInset = 4.dp
