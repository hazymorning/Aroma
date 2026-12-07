package app.aroma.feature.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.aroma.R
import app.aroma.ui.components.AromaAlertDialog
import app.aroma.ui.components.DetailPage
import app.aroma.ui.components.Separator
import app.aroma.ui.components.SettingsRow
import app.aroma.ui.components.Text
import app.aroma.ui.components.TonalBox
import app.aroma.ui.theme.AromaTheme
import app.aroma.ui.theme.PageMargin

private data class License(val component: String, val license: String, val asset: String? = null)

private val licenses =
    listOf(
        License("Newsreader", "SIL Open Font License 1.1", "licenses/OFL-Newsreader.txt"),
        License("Instrument Sans", "SIL Open Font License 1.1", "licenses/OFL-InstrumentSans.txt"),
        License("Android Jetpack (AndroidX, Compose, Room, WorkManager)", "Apache License 2.0"),
        License("Kotlin, kotlinx.coroutines, kotlinx.serialization", "Apache License 2.0"),
        License("OkHttp, Retrofit", "Apache License 2.0"),
        License("Coil", "Apache License 2.0"),
    )

@Composable
fun LicensesScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    var openAsset by rememberSaveable { mutableStateOf<String?>(null) }
    DetailPage(title = stringResource(R.string.settings_licenses), onBack = onBack, modifier = modifier) {
        TonalBox(Modifier.padding(horizontal = PageMargin), contentPadding = PaddingValues()) {
            licenses.forEachIndexed { index, item ->
                if (index > 0) Separator()
                // Only a licence whose full text ships as an asset opens.
                val open = item.asset?.let { asset -> { openAsset = asset } }
                SettingsRow(title = item.component, description = item.license, onClick = open)
            }
        }
    }
    openAsset?.let { asset ->
        LicenseDialog(title = licenses.first { it.asset == asset }.component, asset = asset, onDismiss = { openAsset = null })
    }
}

@Composable
private fun LicenseDialog(title: String, asset: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text =
        remember(asset) {
            context.assets
                .open(asset)
                .bufferedReader()
                .use { reflow(it.readText()) }
        }
    AromaAlertDialog(
        onDismiss = onDismiss,
        title = title,
        confirmLabel = stringResource(R.string.action_close),
        onConfirm = onDismiss,
        content = {
            Text(
                text = text,
                style = AromaTheme.type.bodySmall,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
    )
}

/**
 * Unwraps the 80-column licence files so the text wraps to the dialog.
 * Short all-caps headings keep their own line, and dash rules are dropped.
 */
private fun reflow(text: String): String =
    text
        .split(Regex("""\n\s*\n"""))
        .map { paragraph -> paragraph.lines().map(String::trim).filter { line -> line.any { it != '-' } } }
        .filter { it.isNotEmpty() }
        .joinToString("\n\n") { lines ->
            val heading = lines.first().takeIf { lines.size > 1 && it.length <= 24 && it.none(Char::isLowerCase) }
            if (heading != null) heading + "\n" + lines.drop(1).joinToString(" ") else lines.joinToString(" ")
        }
