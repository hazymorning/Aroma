package app.aroma.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.aroma.R
import app.aroma.appContainer
import app.aroma.core.model.ShoppingListInfo
import app.aroma.data.attempt
import app.aroma.data.onError
import app.aroma.data.toFileError
import app.aroma.ui.components.DecorativeIcon
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.components.messageRes
import app.aroma.ui.theme.AromaActivityTheme
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin
import app.aroma.ui.theme.Space
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Changes the list a shopping widget shows. Before Android 12 it also opens as the widget is added, and going back
 * then cancels adding it.
 */
class ShoppingWidgetConfigActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        val provider = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)?.provider
        if (provider != ComponentName(this, ShoppingWidgetReceiver::class.java)) return finish()
        val glanceId = GlanceAppWidgetManager(this).getGlanceIdBy(widgetId)
        val container = appContainer
        lifecycleScope.launch {
            val chosen = getAppWidgetState(this@ShoppingWidgetConfigActivity, PreferencesGlanceStateDefinition, glanceId)[ChosenList]
            setContent {
                val settings = container.appSettings.collectAsStateWithLifecycle().value ?: return@setContent
                val lists by remember { container.shopping.lists() }.collectAsStateWithLifecycle(emptyList())
                AromaActivityTheme(settings) {
                    ListChoice(lists, chosen, onChoose = { choose(glanceId, it, result) }, onBack = ::finish)
                }
            }
        }
    }

    private fun choose(glanceId: GlanceId, listId: String?, result: Intent) {
        lifecycleScope.launch {
            attempt {
                try {
                    updateAppWidgetState(this@ShoppingWidgetConfigActivity, glanceId) { state ->
                        if (listId == null) state.remove(ChosenList) else state[ChosenList] = listId
                    }
                } catch (error: IOException) {
                    throw error.toFileError()
                }
                ShoppingWidget().update(this@ShoppingWidgetConfigActivity, glanceId)
            }.onSuccess {
                setResult(RESULT_OK, result)
                finish()
            }.onError { Toast.makeText(this@ShoppingWidgetConfigActivity, it.messageRes(), Toast.LENGTH_LONG).show() }
        }
    }
}

@Composable
private fun ListChoice(lists: List<ShoppingListInfo>, chosen: String?, onChoose: (String?) -> Unit, onBack: () -> Unit) {
    DetailPage(
        title = stringResource(R.string.widget_config_title),
        onBack = onBack,
        modifier = Modifier.background(AromaTheme.colors.background),
    ) {
        Text(
            text = stringResource(R.string.widget_config_hint),
            style = AromaTheme.type.body,
            color = AromaTheme.colors.inkSecondary,
            modifier = Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s8),
        )
        TonalBox(
            Modifier.padding(start = PageMargin, end = PageMargin, top = Space.s24).selectableGroup(),
            contentPadding = PaddingValues(),
        ) {
            Choice(
                name = stringResource(R.string.widget_config_follow),
                selected = chosen == null,
                onClick = { onChoose(null) },
                hint = stringResource(R.string.widget_config_follow_hint),
            )
            lists.forEach { list ->
                Separator()
                Choice(list.name, selected = chosen == list.id, onClick = { onChoose(list.id) })
            }
        }
    }
}

@Composable
private fun Choice(name: String, selected: Boolean, onClick: () -> Unit, hint: String? = null) =
    SettingsRow(
        title = name,
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
        description = hint,
        trailing = if (selected) ({ DecorativeIcon(R.drawable.ic_check, AromaTheme.colors.accent) }) else null,
    )
