package app.aroma.widget

import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.LocalContext
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import app.aroma.AppContainer
import app.aroma.R
import app.aroma.appContainer
import app.aroma.core.model.ShoppingList
import app.aroma.core.model.pick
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
import kotlin.time.Duration.Companion.seconds

/** Unset, the widget follows the list open in the app. */
internal val ChosenList = stringPreferencesKey("list")

/** A list's open items by aisle, checked off in place. */
class ShoppingWidget : GlanceAppWidget(errorUiLayout = R.layout.widget_error) {
    override val sizeMode = SizeMode.Exact
    override val previewSizeMode = SizeMode.Responsive(ShoppingLayout.previewSizes)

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

/** Checked items stay in place, struck through, until this long after the last tap, so a slip can be undone at once. */
private val LINGER = 3.seconds
